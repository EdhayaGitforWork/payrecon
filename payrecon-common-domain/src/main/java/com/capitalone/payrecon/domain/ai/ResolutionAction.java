package com.capitalone.payrecon.domain.ai;

/**
 * Permissible actions for case triage resolutions.
 */
public enum ResolutionAction {
    AUTO_RESOLVE_FEE_WAIVER,
    AUTO_RESOLVE_TIMING_DELAY,
    ESCALATE_TO_ANALYST,
    FLAG_DUPLICATE_CHARGEBACK,
    HOLD_FOR_INVESTIGATION
}
