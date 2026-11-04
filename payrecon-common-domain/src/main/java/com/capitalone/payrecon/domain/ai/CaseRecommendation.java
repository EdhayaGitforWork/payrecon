package com.capitalone.payrecon.domain.ai;

import java.math.BigDecimal;
import java.util.List;

/**
 * Structured recommendation record emitted by the Spring AI Triage Agent.
 * Enforced via Spring AI StructuredOutputConverter with schema validation.
 */
public record CaseRecommendation(
    String caseId,
    ResolutionAction action,
    BigDecimal suggestedAdjustmentAmount,
    double confidenceScore,
    String rationale,
    List<String> evidenceCitations,
    boolean requiresSupervisorApproval
) {
    public CaseRecommendation {
        if (confidenceScore < 0.0 || confidenceScore > 1.0) {
            throw new IllegalArgumentException("confidenceScore must be between 0.0 and 1.0");
        }
    }
}
