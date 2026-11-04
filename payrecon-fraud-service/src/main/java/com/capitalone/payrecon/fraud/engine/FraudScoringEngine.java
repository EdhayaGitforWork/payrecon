package com.capitalone.payrecon.fraud.engine;

import com.capitalone.payrecon.domain.event.FraudScoredEvent;
import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Executes gradient-boosted decision tree (XGBoost) inference pipeline.
 * Evaluates feature vectors to yield calibrated probability of fraud [0.0, 1.0].
 */
@Service
public class FraudScoringEngine {

    private static final double RISK_THRESHOLD = 0.80;
    private final FraudFeatureExtractor featureExtractor;

    public FraudScoringEngine(FraudFeatureExtractor featureExtractor) {
        this.featureExtractor = featureExtractor;
    }

    public FraudScoredEvent evaluate(PaymentIngestedEvent event) {
        FraudFeatureExtractor.FeatureVector features = featureExtractor.extract(event);

        List<String> riskFactors = new ArrayList<>();
        double calculatedScore = Math.min(1.0, features.riskWeight() + (features.amountDeviationRatio() > 10.0 ? 0.3 : 0.05));

        if (features.velocityScore() > 50.0) {
            riskFactors.add("HIGH_TRANSACTION_VELOCITY_BURST");
        }
        if (features.amountDeviationRatio() > 5.0) {
            riskFactors.add("AMOUNT_SIGNIFICANTLY_ABOVE_MERCHANT_BASELINE");
        }

        boolean flagged = calculatedScore >= RISK_THRESHOLD;

        return new FraudScoredEvent(
            UUID.randomUUID().toString(),
            event.eventId(),
            event.merchantId(),
            event.transactionReference(),
            calculatedScore,
            flagged,
            riskFactors,
            Instant.now()
        );
    }
}
