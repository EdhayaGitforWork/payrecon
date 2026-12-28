package com.capitalone.payrecon.fraud.engine;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies exact training-serving feature parity between the Java online FraudFeatureExtractor
 * and the shared Databricks/Spark contract in databricks/contracts/fraud_feature_parity_cases.json.
 */
class FraudFeatureParityTest {

    @Test
    @SuppressWarnings("unchecked")
    void javaOnlineExtractorMatchesSharedDatabricksFeatureContract() throws Exception {
        Path contractPath = Path.of("..", "databricks", "contracts", "fraud_feature_parity_cases.json");
        assertThat(Files.exists(contractPath)).as("Shared feature parity contract must exist").isTrue();

        ObjectMapper mapper = new ObjectMapper();
        JsonNode contract = mapper.readTree(Files.readString(contractPath));

        Map<String, Map<String, Double>> inMemoryZSets = new ConcurrentHashMap<>();

        ZSetOperations<String, String> inMemoryZSetOps = (ZSetOperations<String, String>) Proxy.newProxyInstance(
            ZSetOperations.class.getClassLoader(),
            new Class<?>[] { ZSetOperations.class },
            (proxy, method, args) -> switch (method.getName()) {
                case "add" -> {
                    String key = (String) args[0];
                    String member = (String) args[1];
                    double score = (Double) args[2];
                    inMemoryZSets.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(member, score);
                    yield Boolean.TRUE;
                }
                case "removeRangeByScore" -> {
                    String key = (String) args[0];
                    double min = (Double) args[1];
                    double max = (Double) args[2];
                    Map<String, Double> entries = inMemoryZSets.get(key);
                    if (entries == null) yield 0L;
                    long before = entries.size();
                    entries.entrySet().removeIf(e -> e.getValue() >= min && e.getValue() <= max);
                    yield before - entries.size();
                }
                case "count" -> {
                    String key = (String) args[0];
                    double min = (Double) args[1];
                    double max = (Double) args[2];
                    Map<String, Double> entries = inMemoryZSets.get(key);
                    if (entries == null) yield 0L;
                    yield entries.values().stream().filter(s -> s >= min && s <= max).count();
                }
                default -> null;
            }
        );

        StringRedisTemplate inMemoryRedis = new StringRedisTemplate() {
            @Override
            public ZSetOperations<String, String> opsForZSet() {
                return inMemoryZSetOps;
            }

            @Override
            public Boolean expire(String key, Duration timeout) {
                return Boolean.TRUE;
            }
        };

        FraudFeatureExtractor extractor = new FraudFeatureExtractor(inMemoryRedis);

        for (JsonNode testCase : contract.get("cases")) {
            String caseName = testCase.get("name").asText();
            String merchantId = testCase.get("merchantId").asText();
            PaymentRail rail = PaymentRail.valueOf(testCase.get("rail").asText());
            BigDecimal amount = new BigDecimal(testCase.get("amount").asText());
            long eventTsMs = testCase.get("eventTsMs").asLong();

            // Pre-populate prior events into the merchant's Redis ZSET
            String zsetKey = "fraud:velocity:zset:" + merchantId;
            int idx = 0;
            for (JsonNode priorTs : testCase.get("priorEventTsMs")) {
                long ts = priorTs.asLong();
                inMemoryZSetOps.add(zsetKey, "prior-" + idx++ + ":" + ts, (double) ts);
            }

            Map<String, String> metadata = new HashMap<>();
            testCase.get("metadata").fields().forEachRemaining(e -> metadata.put(e.getKey(), e.getValue().asText()));

            PaymentIngestedEvent event = new PaymentIngestedEvent(
                "evt-" + caseName,
                "idemp-" + caseName,
                merchantId,
                "TXN-" + caseName,
                amount,
                "USD",
                rail,
                "prov-" + caseName,
                Instant.ofEpochMilli(eventTsMs),
                metadata
            );

            FraudFeatureExtractor.FeatureVector actual = extractor.extract(event);
            JsonNode expected = testCase.get("expected");

            assertThat(actual.velocity5m())
                .as("%s: velocity_5m", caseName)
                .isEqualTo(expected.get("velocity_5m").asDouble());
            assertThat(BigDecimal.valueOf(actual.amountDeviationRatio()))
                .as("%s: amount_deviation_ratio", caseName)
                .isEqualByComparingTo(expected.get("amount_deviation_ratio").asText());
            assertThat(actual.geoIpMismatch() ? 1.0 : 0.0)
                .as("%s: geo_ip_mismatch", caseName)
                .isEqualTo(expected.get("geo_ip_mismatch").asDouble());
            assertThat(actual.highRiskRail() ? 1.0 : 0.0)
                .as("%s: high_risk_rail", caseName)
                .isEqualTo(expected.get("high_risk_rail").asDouble());
        }
    }
}
