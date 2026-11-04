package com.capitalone.payrecon.domain.event;

import com.capitalone.payrecon.domain.model.PaymentRail;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Event published to Kafka 'payments.reconciled' when 3-way match succeeds.
 */
public record ReconciliationResultEvent(
    String reconciliationId,
    String merchantId,
    String transactionReference,
    BigDecimal grossAmount,
    BigDecimal feeAmount,
    BigDecimal netAmount,
    PaymentRail rail,
    Instant reconciledAt
) {}
