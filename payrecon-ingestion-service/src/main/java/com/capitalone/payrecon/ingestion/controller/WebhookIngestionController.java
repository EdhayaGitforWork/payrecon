package com.capitalone.payrecon.ingestion.controller;

import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import com.capitalone.payrecon.ingestion.idempotency.IdempotencyService;
import com.capitalone.payrecon.ingestion.producer.KafkaPaymentProducer;
import com.capitalone.payrecon.ingestion.security.HmacSignatureValidator;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ingest")
public class WebhookIngestionController {

    private static final Logger log = LoggerFactory.getLogger(WebhookIngestionController.class);

    private final HmacSignatureValidator signatureValidator;
    private final IdempotencyService idempotencyService;
    private final KafkaPaymentProducer kafkaPaymentProducer;

    @Value("${payrecon.security.webhook-secret:default-secret-key-replace-in-vault}")
    private String webhookSecret;

    public WebhookIngestionController(
        HmacSignatureValidator signatureValidator,
        IdempotencyService idempotencyService,
        KafkaPaymentProducer kafkaPaymentProducer
    ) {
        this.signatureValidator = signatureValidator;
        this.idempotencyService = idempotencyService;
        this.kafkaPaymentProducer = kafkaPaymentProducer;
    }

    @PostMapping("/webhook/{rail}")
    @CircuitBreaker(name = "paymentProviderIngress", fallbackMethod = "ingressFallback")
    public ResponseEntity<Map<String, Object>> ingestWebhook(
        @PathVariable("rail") String railParam,
        @RequestHeader(value = "X-Signature-SHA256", required = false) String signature,
        @RequestHeader(value = "Idempotency-Key", required = false) String clientKey,
        @RequestBody Map<String, Object> payload
    ) {
        String payloadStr = payload.toString();
        
        // 1. HMAC Signature Verification
        if (signature != null && !signatureValidator.isValidSignature(payloadStr, signature, webhookSecret)) {
            log.warn("Invalid HMAC signature received for rail: {}", railParam);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid signature"));
        }

        // 2. Idempotency Check
        String idempKey = clientKey != null ? clientKey : UUID.randomUUID().toString();
        if (!idempotencyService.acquire(idempKey, String.valueOf(payloadStr.hashCode()))) {
            log.info("Duplicate webhook event suppressed for idempotency key: {}", idempKey);
            return ResponseEntity.status(HttpStatus.OK).body(Map.of(
                "status", "DUPLICATE_SUPPRESSED",
                "idempotencyKey", idempKey
            ));
        }

        // 3. Normalize into PaymentIngestedEvent (preserving rail/settlement/risk metadata)
        String merchantId = (String) payload.getOrDefault("merchantId", "UNKNOWN_MERCHANT");
        String txnRef = (String) payload.getOrDefault("transactionReference", UUID.randomUUID().toString());
        BigDecimal amount = new BigDecimal(String.valueOf(payload.getOrDefault("amount", "0.00")));
        String currency = (String) payload.getOrDefault("currency", "USD");
        PaymentRail rail = PaymentRail.valueOf(railParam.toUpperCase());

        java.util.Map<String, String> metadata = new java.util.HashMap<>();
        metadata.put("rawEventSource", railParam);
        for (String key : java.util.List.of(
            "eventLeg", "authorizedAmount", "settledAmount", "clearingFee",
            "settlementMissing", "geoIpMismatch", "merchantBaselineAmount"
        )) {
            if (payload.containsKey(key) && payload.get(key) != null) {
                metadata.put(key, String.valueOf(payload.get(key)));
            }
        }

        PaymentIngestedEvent event = new PaymentIngestedEvent(
            UUID.randomUUID().toString(),
            idempKey,
            merchantId,
            txnRef,
            amount,
            currency,
            rail,
            (String) payload.get("providerTxnId"),
            Instant.now(),
            metadata
        );

        // 4. Publish to Kafka
        kafkaPaymentProducer.publish(event);

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
            "status", "ACCEPTED",
            "eventId", event.eventId(),
            "idempotencyKey", idempKey
        ));
    }

    public ResponseEntity<Map<String, Object>> ingressFallback(
        String railParam,
        String signature,
        String clientKey,
        Map<String, Object> payload,
        Throwable throwable
    ) {
        log.error("Circuit breaker opened for payment rail: {}. Error: {}", railParam, throwable.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
            "error", "Provider ingress temporarily degraded. Circuit breaker open.",
            "retryAfterSeconds", 30
        ));
    }
}
