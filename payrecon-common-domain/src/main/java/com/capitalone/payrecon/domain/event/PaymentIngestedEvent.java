package com.capitalone.payrecon.domain.event;

import com.capitalone.payrecon.domain.model.PaymentRail;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * Event published to Kafka 'payments.ingested' topic after HMAC verification and idempotency check.
 * Partition key: merchantId.
 */
public record PaymentIngestedEvent(
    String eventId,
    String idempotencyKey,
    String merchantId,
    String transactionReference,
    BigDecimal amount,
    String currency,
    PaymentRail paymentRail,
    String providerTransactionId,
    Instant timestamp,
    Map<String, String> metadata
) {}
