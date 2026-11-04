package com.capitalone.payrecon.domain.model;

/**
 * Categorization of reconciliation breaks and settlement variances.
 */
public enum ReconciliationBreakReason {
    AMOUNT_DISCREPANCY,
    INTERCHANGE_FEE_MISMATCH,
    DUPLICATE_CAPTURE,
    MISSING_AUTH_LEG,
    MISSING_SETTLEMENT_LEG,
    CURRENCY_FX_VARIANCE,
    SETTLEMENT_TIMEOUT_EXPIRED,
    SUSPECTED_FRAUD_HOLD
}
