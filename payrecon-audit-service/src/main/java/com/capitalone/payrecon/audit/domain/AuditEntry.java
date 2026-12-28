package com.capitalone.payrecon.audit.domain;

import java.time.Instant;

/**
 * Immutable WORM (Write-Once-Read-Many) SOX 404 audit record linked via a SHA-256 cryptographic hash chain.
 * Any post-hoc modification to an entry invalidates all subsequent hashes in the chain.
 */
public record AuditEntry(
    long sequenceNumber,
    String entryId,
    String traceId,
    String merchantId,
    String transactionReference,
    String eventType,
    String complianceSeverity,
    String retentionPolicy,
    String sourceTopic,
    String actorId,
    String payloadSummary,
    String previousHash,
    String entryHash,
    Instant recordedAt
) {}
