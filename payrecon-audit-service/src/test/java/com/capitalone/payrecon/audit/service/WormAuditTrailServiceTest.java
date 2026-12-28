package com.capitalone.payrecon.audit.service;

import com.capitalone.payrecon.audit.context.AuditTraceContext;
import com.capitalone.payrecon.audit.domain.AuditEntry;
import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import com.capitalone.payrecon.domain.model.TransactionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class WormAuditTrailServiceTest {

    private WormAuditTrailService service;

    @BeforeEach
    void setUp() {
        service = new WormAuditTrailService(new StatusComplianceClassifier());
    }

    @Test
    void recordsBatchOnVirtualThreadsWithScopedValueAndPreservesHashChainIntegrity() {
        List<WormAuditTrailService.BatchAuditRequest> batch = IntStream.rangeClosed(1, 25)
            .mapToObj(i -> new WormAuditTrailService.BatchAuditRequest(
                new AuditTraceContext("trace-" + i, "MERCHANT_ACME", "payments.reconciled", "matching-engine"),
                "TXN-" + i,
                "PAYMENT_RECONCILED",
                new TransactionStatus.Reconciled(Instant.now(), "BATCH-" + i),
                "gross=1000.00,net=975.00"
            ))
            .toList();

        List<AuditEntry> recorded = service.recordBatchOnVirtualThreads(batch);

        assertThat(recorded).hasSize(25);
        assertThat(AuditTraceContext.CURRENT.isBound()).isFalse(); // ScopedValue auto-unbound after scope exits

        var verification = service.verifyChainIntegrity();
        assertThat(verification.intact()).isTrue();
        assertThat(verification.totalEntries()).isEqualTo(25);
        assertThat(verification.firstTamperedSequence()).isEqualTo(-1L);
    }

    @Test
    void detectsTamperedAuditEntryInSha256HashChain() {
        AuditTraceContext ctx = new AuditTraceContext("trace-1", "MERCHANT_GLOBAL", "payments.mismatched", "matching-engine");

        service.recordWithContext(
            ctx, "TXN-1", "RECONCILIATION_BREAK",
            new TransactionStatus.Mismatched(Instant.now(), ReconciliationBreakReason.AMOUNT_DISCREPANCY, "Short $20"),
            "variance=20.00"
        );
        AuditEntry second = service.recordWithContext(
            ctx, "TXN-2", "FRAUD_FLAGGED",
            new TransactionStatus.FlaggedFraud(Instant.now(), 0.91, "GEO_IP_MISMATCH"),
            "score=0.91"
        );
        service.recordWithContext(
            ctx, "TXN-3", "CASE_RESOLVED",
            new TransactionStatus.Resolved(Instant.now(), "MANUAL", "supervisor_1"),
            "approved=true"
        );

        assertThat(service.verifyChainIntegrity().intact()).isTrue();

        // Simulate post-hoc payload tampering on entry #2
        AuditEntry tampered = new AuditEntry(
            second.sequenceNumber(), second.entryId(), second.traceId(), second.merchantId(),
            second.transactionReference(), second.eventType(), second.complianceSeverity(),
            second.retentionPolicy(), second.sourceTopic(), second.actorId(),
            "score=0.05", // Tampered payload!
            second.previousHash(), second.entryHash(), second.recordedAt()
        );
        service.replaceEntryForTamperTest(1, tampered);

        var verification = service.verifyChainIntegrity();
        assertThat(verification.intact()).isFalse();
        assertThat(verification.firstTamperedSequence()).isEqualTo(2L);
    }
}
