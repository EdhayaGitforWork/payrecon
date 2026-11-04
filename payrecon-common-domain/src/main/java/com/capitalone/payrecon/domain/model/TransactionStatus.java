package com.capitalone.payrecon.domain.model;

import java.time.Instant;

/**
 * Sealed interface representing exhaustive transaction reconciliation states.
 * Guarantees compile-time exhaustiveness in switch expressions across the state machine.
 */
public sealed interface TransactionStatus {

    record Ingested(Instant ingestedAt) implements TransactionStatus {}

    record Authorized(Instant authorizedAt, String authCode) implements TransactionStatus {}

    record Captured(Instant capturedAt, String captureBatchId) implements TransactionStatus {}

    record Reconciled(Instant matchedAt, String reconciliationBatchId) implements TransactionStatus {}

    record Mismatched(Instant breakDetectedAt, ReconciliationBreakReason reason, String details) implements TransactionStatus {}

    record FlaggedFraud(Instant flaggedAt, double riskScore, String triggerRule) implements TransactionStatus {}

    record UnderReview(Instant assignedAt, String analystId) implements TransactionStatus {}

    record Resolved(Instant resolvedAt, String resolutionMethod, String approvedBy) implements TransactionStatus {}
}
