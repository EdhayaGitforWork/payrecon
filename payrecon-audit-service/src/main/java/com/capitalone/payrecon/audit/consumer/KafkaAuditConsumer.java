package com.capitalone.payrecon.audit.consumer;

import com.capitalone.payrecon.audit.context.AuditTraceContext;
import com.capitalone.payrecon.audit.service.WormAuditTrailService;
import com.capitalone.payrecon.domain.event.FraudScoredEvent;
import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import com.capitalone.payrecon.domain.event.ReconciliationBreakEvent;
import com.capitalone.payrecon.domain.event.ReconciliationResultEvent;
import com.capitalone.payrecon.domain.model.TransactionStatus;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Listens across core PayRecon Kafka topics to capture an immutable SOX 404 WORM audit trail.
 */
@Component
public class KafkaAuditConsumer {

    private final WormAuditTrailService auditTrailService;

    public KafkaAuditConsumer(WormAuditTrailService auditTrailService) {
        this.auditTrailService = auditTrailService;
    }

    @KafkaListener(topics = "payments.ingested", groupId = "audit-compliance-group")
    public void onPaymentIngested(
        PaymentIngestedEvent event,
        @Header(value = "traceparent", required = false) String traceId,
        @Header(KafkaHeaders.RECEIVED_TOPIC) String topic
    ) {
        AuditTraceContext ctx = new AuditTraceContext(
            traceId != null ? traceId : UUID.randomUUID().toString(),
            event.merchantId(),
            topic,
            "payrecon-ingestion-service"
        );
        auditTrailService.recordWithContext(
            ctx,
            event.transactionReference(),
            "PAYMENT_INGESTED",
            new TransactionStatus.Ingested(event.timestamp()),
            "rail=" + event.paymentRail() + ",amount=" + event.amount() + " " + event.currency()
        );
    }

    @KafkaListener(topics = "fraud.flagged", groupId = "audit-compliance-group")
    public void onFraudFlagged(
        FraudScoredEvent event,
        @Header(value = "traceparent", required = false) String traceId,
        @Header(KafkaHeaders.RECEIVED_TOPIC) String topic
    ) {
        AuditTraceContext ctx = new AuditTraceContext(
            traceId != null ? traceId : UUID.randomUUID().toString(),
            event.merchantId(),
            topic,
            "payrecon-fraud-service"
        );
        auditTrailService.recordWithContext(
            ctx,
            event.transactionReference(),
            "FRAUD_FLAGGED",
            new TransactionStatus.FlaggedFraud(event.scoredAt(), event.riskScore(), String.join(",", event.riskFactors())),
            "riskScore=" + event.riskScore() + ",factors=" + event.riskFactors()
        );
    }

    @KafkaListener(topics = "payments.reconciled", groupId = "audit-compliance-group")
    public void onReconciled(
        ReconciliationResultEvent event,
        @Header(value = "traceparent", required = false) String traceId,
        @Header(KafkaHeaders.RECEIVED_TOPIC) String topic
    ) {
        AuditTraceContext ctx = new AuditTraceContext(
            traceId != null ? traceId : UUID.randomUUID().toString(),
            event.merchantId(),
            topic,
            "payrecon-matching-engine"
        );
        auditTrailService.recordWithContext(
            ctx,
            event.transactionReference(),
            "PAYMENT_RECONCILED",
            new TransactionStatus.Reconciled(event.reconciledAt(), event.reconciliationId()),
            "gross=" + event.grossAmount() + ",fee=" + event.feeAmount() + ",net=" + event.netAmount()
        );
    }

    @KafkaListener(topics = "payments.mismatched", groupId = "audit-compliance-group")
    public void onMismatched(
        ReconciliationBreakEvent event,
        @Header(value = "traceparent", required = false) String traceId,
        @Header(KafkaHeaders.RECEIVED_TOPIC) String topic
    ) {
        AuditTraceContext ctx = new AuditTraceContext(
            traceId != null ? traceId : UUID.randomUUID().toString(),
            event.merchantId(),
            topic,
            "payrecon-matching-engine"
        );
        auditTrailService.recordWithContext(
            ctx,
            event.transactionReference(),
            "RECONCILIATION_BREAK",
            new TransactionStatus.Mismatched(event.detectedAt(), event.reason(), event.details()),
            "caseId=" + event.caseId() + ",variance=" + event.varianceAmount() + ",reason=" + event.reason()
        );
    }
}
