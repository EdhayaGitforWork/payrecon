package com.capitalone.payrecon.domain.event;

import java.time.Instant;
import java.util.List;

/**
 * Event published after inline XGBoost risk scoring.
 */
public record FraudScoredEvent(
    String scoringId,
    String eventId,
    String merchantId,
    String transactionReference,
    double riskScore,
    boolean flagged,
    List<String> riskFactors,
    Instant scoredAt
) {}
