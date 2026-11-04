package com.capitalone.payrecon.domain.event;

import com.capitalone.payrecon.domain.model.PaymentRail;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Event published to Kafka 'payments.mismatched' when discrepancy or timeout is detected.
 */
public record ReconciliationBreakEvent(
    String breakId,
    String caseId,
    String merchantId,
    String transactionReference,
    BigDecimal expectedAmount,
    BigDecimal actualAmount,
    BigDecimal varianceAmount,
    ReconciliationBreakReason reason,
    PaymentRail rail,
    String details,
    Instant detectedAt
) {}
