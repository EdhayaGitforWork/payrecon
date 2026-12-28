package com.capitalone.payrecon.fraud.engine;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Map;

/**
 * Extracts real-time 4-dimensional numerical feature vectors for ONNX XGBoost inference:
 * [0] velocity_5m             - Rolling 5-minute event-time merchant count in Redis ZSET (t - 299999ms .. t]
 * [1] amount_deviation_ratio  - Ratio of transaction amount vs. merchant baseline (4 dp, HALF_UP)
 * [2] geo_ip_mismatch         - 1.0 if geo/IP mismatch metadata flag is "true" (case-insensitive), else 0.0
 * [3] high_risk_rail          - 1.0 for card-not-present PSP rails (STRIPE, ADYEN), else 0.0
 *
 * Matches databricks/payrecon_features/spark_features.py and databricks/contracts/fraud_feature_parity_cases.json
 * to prevent training-serving skew between Databricks offline training and online Java scoring.
 */
@Component
public class FraudFeatureExtractor {

    private final StringRedisTemplate redisTemplate;
    private static final String VELOCITY_PREFIX = "fraud:velocity:zset:";
    private static final long VELOCITY_WINDOW_MS = 300_000L;
    private static final BigDecimal DEFAULT_BASELINE_AMOUNT = new BigDecimal("500.00");

    public FraudFeatureExtractor(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public record FeatureVector(
        double velocity5m,
        double amountDeviationRatio,
        boolean geoIpMismatch,
        boolean highRiskRail
    ) {
        public float[] toOnnxInput() {
            return new float[] {
                (float) velocity5m,
                (float) amountDeviationRatio,
                geoIpMismatch ? 1.0f : 0.0f,
                highRiskRail ? 1.0f : 0.0f
            };
        }
    }

    public FeatureVector extract(PaymentIngestedEvent event) {
        String velocityKey = VELOCITY_PREFIX + event.merchantId();
        long eventTsMs = event.timestamp().toEpochMilli();
        double windowStartInclusive = (double) (eventTsMs - (VELOCITY_WINDOW_MS - 1));

        ZSetOperations<String, String> zSetOps = redisTemplate.opsForZSet();
        String member = event.eventId() + ":" + eventTsMs;
        zSetOps.add(velocityKey, member, (double) eventTsMs);
        zSetOps.removeRangeByScore(velocityKey, Double.NEGATIVE_INFINITY, (double) (eventTsMs - VELOCITY_WINDOW_MS));
        Long count = zSetOps.count(velocityKey, windowStartInclusive, (double) eventTsMs);
        redisTemplate.expire(velocityKey, Duration.ofMinutes(10));

        double velocity = count != null ? count.doubleValue() : 1.0;

        Map<String, String> meta = event.metadata() != null ? event.metadata() : Map.of();
        BigDecimal baselineAmount = parseBaseline(meta.get("merchantBaselineAmount"));
        double deviationRatio = event.amount()
            .divide(baselineAmount, 4, RoundingMode.HALF_UP)
            .doubleValue();

        boolean geoIpMismatch = "true".equalsIgnoreCase(meta.get("geoIpMismatch"));
        boolean highRiskRail = event.paymentRail() == PaymentRail.STRIPE
            || event.paymentRail() == PaymentRail.ADYEN;

        return new FeatureVector(velocity, deviationRatio, geoIpMismatch, highRiskRail);
    }

    private static BigDecimal parseBaseline(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_BASELINE_AMOUNT;
        }
        BigDecimal parsed = new BigDecimal(raw.trim());
        return parsed.compareTo(BigDecimal.ZERO) > 0 ? parsed : DEFAULT_BASELINE_AMOUNT;
    }
}
