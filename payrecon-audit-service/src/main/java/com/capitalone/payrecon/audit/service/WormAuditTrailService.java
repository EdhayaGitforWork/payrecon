package com.capitalone.payrecon.audit.service;

import com.capitalone.payrecon.audit.context.AuditTraceContext;
import com.capitalone.payrecon.audit.domain.AuditEntry;
import com.capitalone.payrecon.domain.model.TransactionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Append-only, tamper-evident SOX 404 WORM Audit Chain service.
 * Demonstrates Java 25 LTS capabilities:
 * - Scoped Values (JEP 506) for immutable context propagation across Virtual Threads
 * - Virtual Threads (non-pinning synchronized blocks via JEP 491) for concurrent batch verification
 * - Exhaustive sealed record-pattern classification via StatusComplianceClassifier
 */
@Service
public class WormAuditTrailService {

    private static final Logger log = LoggerFactory.getLogger(WormAuditTrailService.class);
    public static final String GENESIS_HASH = "0".repeat(64);

    private final StatusComplianceClassifier classifier;
    private final List<AuditEntry> wormLedger = new ArrayList<>();
    private final AtomicLong sequenceGenerator = new AtomicLong(0);

    public record ChainVerificationResult(
        boolean intact,
        int totalEntries,
        long firstTamperedSequence,
        String headHash
    ) {}

    public WormAuditTrailService(StatusComplianceClassifier classifier) {
        this.classifier = classifier;
    }

    /**
     * Records an immutable audit entry inside a Java 25 ScopedValue context.
     */
    public AuditEntry recordWithContext(
        AuditTraceContext traceContext,
        String transactionReference,
        String eventType,
        TransactionStatus status,
        String payloadSummary
    ) {
        try {
            return ScopedValue.where(AuditTraceContext.CURRENT, traceContext)
                .call(() -> appendEntry(transactionReference, eventType, status, payloadSummary));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to record WORM audit entry", ex);
        }
    }

    /**
     * Appends a batch of audit events concurrently using Java 25 Virtual Threads while
     * preserving strict cryptographic chain ordering under non-pinning synchronization (JEP 491).
     */
    public List<AuditEntry> recordBatchOnVirtualThreads(List<BatchAuditRequest> requests) {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<AuditEntry>> futures = requests.stream()
                .map(req -> executor.submit(() ->
                    recordWithContext(req.context(), req.transactionReference(), req.eventType(), req.status(), req.payloadSummary())
                ))
                .toList();

            List<AuditEntry> results = new ArrayList<>(futures.size());
            for (Future<AuditEntry> future : futures) {
                results.add(future.get());
            }
            return results;
        } catch (Exception ex) {
            throw new IllegalStateException("Virtual thread batch audit recording failed", ex);
        }
    }

    public record BatchAuditRequest(
        AuditTraceContext context,
        String transactionReference,
        String eventType,
        TransactionStatus status,
        String payloadSummary
    ) {}

    private AuditEntry appendEntry(
        String transactionReference,
        String eventType,
        TransactionStatus status,
        String payloadSummary
    ) {
        AuditTraceContext ctx = AuditTraceContext.CURRENT.get();
        var classification = classifier.classify(status);

        // Java 24/25 JEP 491 ensures synchronized does not pin Virtual Thread carrier threads
        synchronized (wormLedger) {
            long seq = sequenceGenerator.incrementAndGet();
            String previousHash = wormLedger.isEmpty()
                ? GENESIS_HASH
                : wormLedger.getLast().entryHash();

            Instant now = Instant.now();
            String entryId = "AUD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            String hash = computeSha256(
                seq, entryId, ctx.traceId(), ctx.merchantId(),
                transactionReference, eventType, classification.severity(),
                payloadSummary, previousHash, now
            );

            AuditEntry entry = new AuditEntry(
                seq,
                entryId,
                ctx.traceId(),
                ctx.merchantId(),
                transactionReference,
                eventType,
                classification.severity(),
                classification.retentionPolicy(),
                ctx.sourceTopic(),
                ctx.actorId(),
                payloadSummary,
                previousHash,
                hash,
                now
            );

            wormLedger.add(entry);
            if (classification.requiresRegulatoryAlert()) {
                log.warn("REGULATORY AUDIT ALERT: seq={}, severity={}, merchant={}, txnRef={}",
                    seq, classification.severity(), ctx.merchantId(), transactionReference);
            }
            return entry;
        }
    }

    /**
     * Recomputes every SHA-256 link in the WORM chain to prove zero tampering for SOX 404 auditors.
     */
    public ChainVerificationResult verifyChainIntegrity() {
        List<AuditEntry> snapshot;
        synchronized (wormLedger) {
            snapshot = List.copyOf(wormLedger);
        }

        String expectedPrev = GENESIS_HASH;
        for (AuditEntry entry : snapshot) {
            if (!expectedPrev.equals(entry.previousHash())) {
                return new ChainVerificationResult(false, snapshot.size(), entry.sequenceNumber(), expectedPrev);
            }
            String recomputed = computeSha256(
                entry.sequenceNumber(), entry.entryId(), entry.traceId(), entry.merchantId(),
                entry.transactionReference(), entry.eventType(), entry.complianceSeverity(),
                entry.payloadSummary(), entry.previousHash(), entry.recordedAt()
            );
            if (!recomputed.equals(entry.entryHash())) {
                return new ChainVerificationResult(false, snapshot.size(), entry.sequenceNumber(), expectedPrev);
            }
            expectedPrev = entry.entryHash();
        }

        return new ChainVerificationResult(true, snapshot.size(), -1L, expectedPrev);
    }

    public List<AuditEntry> getEntriesForMerchant(String merchantId) {
        synchronized (wormLedger) {
            return wormLedger.stream()
                .filter(e -> e.merchantId().equals(merchantId))
                .toList();
        }
    }

    public List<AuditEntry> getAllEntries() {
        synchronized (wormLedger) {
            return List.copyOf(wormLedger);
        }
    }

    // Package-private hook used exclusively in unit tests to simulate tampering detection
    void replaceEntryForTamperTest(int index, AuditEntry tampered) {
        synchronized (wormLedger) {
            wormLedger.set(index, tampered);
        }
    }

    static String computeSha256(
        long seq,
        String entryId,
        String traceId,
        String merchantId,
        String txnRef,
        String eventType,
        String severity,
        String payloadSummary,
        String previousHash,
        Instant recordedAt
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String canonical = String.join("|",
                String.valueOf(seq), entryId, traceId, merchantId,
                txnRef, eventType, severity, payloadSummary, previousHash, recordedAt.toString()
            );
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
