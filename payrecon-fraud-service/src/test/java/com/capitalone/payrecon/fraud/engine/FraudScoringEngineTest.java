package com.capitalone.payrecon.fraud.engine;

import com.capitalone.payrecon.domain.event.FraudScoredEvent;
import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class FraudScoringEngineTest {

    private AtomicLong simulatedVelocity;
    private FraudScoringEngine scoringEngine;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        simulatedVelocity = new AtomicLong(1L);

        ZSetOperations<String, String> stubZSetOps = (ZSetOperations<String, String>) Proxy.newProxyInstance(
            ZSetOperations.class.getClassLoader(),
            new Class<?>[] { ZSetOperations.class },
            (proxy, method, args) -> switch (method.getName()) {
                case "add" -> Boolean.TRUE;
                case "removeRangeByScore" -> 0L;
                case "count" -> simulatedVelocity.get();
                default -> null;
            }
        );

        StringRedisTemplate stubRedisTemplate = new StringRedisTemplate() {
            @Override
            public ZSetOperations<String, String> opsForZSet() {
                return stubZSetOps;
            }

            @Override
            public Boolean expire(String key, Duration timeout) {
                return Boolean.TRUE;
            }
        };

        FraudFeatureExtractor extractor = new FraudFeatureExtractor(stubRedisTemplate);
        scoringEngine = new FraudScoringEngine(
            extractor,
            new DefaultResourceLoader(),
            "classpath:models/fraud-xgboost.onnx"
        );
        scoringEngine.loadModel();
    }

    @AfterEach
    void tearDown() {
        scoringEngine.closeModel();
    }

    @Test
    void lowRiskTransactionScoresBelowThresholdViaOnnxModel() {
        simulatedVelocity.set(2L);

        PaymentIngestedEvent normalPayment = new PaymentIngestedEvent(
            "evt-1", "idemp-1", "MERCHANT_ACME", "TXN-100",
            new BigDecimal("450.00"), "USD", PaymentRail.FEDNOW,
            "prov-1", Instant.now(), Map.of("geoIpMismatch", "false")
        );

        FraudScoredEvent scored = scoringEngine.evaluate(normalPayment);

        assertThat(scored.flagged()).isFalse();
        assertThat(scored.riskScore()).isBetween(0.0, 0.25);
        assertThat(scored.riskFactors()).isEmpty();
    }

    @Test
    void highVelocityAmountDeviationAndGeoMismatchFlagsFraudViaOnnxModel() {
        simulatedVelocity.set(85L);

        PaymentIngestedEvent riskyPayment = new PaymentIngestedEvent(
            "evt-2", "idemp-2", "MERCHANT_SUSPECT", "TXN-200",
            new BigDecimal("6000.00"), "USD", PaymentRail.STRIPE,
            "prov-2", Instant.now(), Map.of("geoIpMismatch", "true")
        );

        FraudScoredEvent scored = scoringEngine.evaluate(riskyPayment);

        assertThat(scored.flagged()).isTrue();
        assertThat(scored.riskScore()).isGreaterThanOrEqualTo(0.75);
        assertThat(scored.riskFactors())
            .contains("HIGH_TRANSACTION_VELOCITY_BURST", "AMOUNT_ABOVE_MERCHANT_BASELINE", "GEO_IP_MISMATCH");
    }
}
