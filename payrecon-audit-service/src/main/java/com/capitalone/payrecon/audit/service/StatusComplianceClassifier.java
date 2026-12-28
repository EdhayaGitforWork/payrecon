package com.capitalone.payrecon.audit.service;

import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import com.capitalone.payrecon.domain.model.TransactionStatus;
import org.springframework.stereotype.Component;

/**
 * Classifies SOX 404 & SR 11-7 compliance severity and WORM retention policy using
 * Java 25 exhaustive pattern-matching switch, record patterns, guarded patterns,
 * and unnamed variables (_) over the Java 17 sealed TransactionStatus hierarchy.
 */
@Component
public class StatusComplianceClassifier {

    public record ComplianceClassification(
        String severity,
        String retentionPolicy,
        boolean requiresRegulatoryAlert
    ) {}

    public ComplianceClassification classify(TransactionStatus status) {
        return switch (status) {
            case TransactionStatus.FlaggedFraud(_, double riskScore, _) when riskScore >= 0.85 ->
                new ComplianceClassification("CRITICAL_AML_FRAUD", "WORM_7_YEARS_FINCEN", true);

            case TransactionStatus.FlaggedFraud(_, _, _) ->
                new ComplianceClassification("HIGH_FRAUD_REVIEW", "WORM_7_YEARS_SOX", false);

            case TransactionStatus.Mismatched(_, ReconciliationBreakReason reason, _)
                when reason == ReconciliationBreakReason.DUPLICATE_CAPTURE
                  || reason == ReconciliationBreakReason.MISSING_AUTH_LEG ->
                new ComplianceClassification("HIGH_CONTROL_BREAK", "WORM_7_YEARS_SOX", true);

            case TransactionStatus.Mismatched(_, _, _) ->
                new ComplianceClassification("MEDIUM_RECON_BREAK", "WORM_7_YEARS_SOX", false);

            case TransactionStatus.Resolved(_, _, String approvedBy)
                when "AI_AUTONOMOUS_POLICY".equals(approvedBy) ->
                new ComplianceClassification("SR_11_7_AI_DECISION", "WORM_7_YEARS_MODEL_RISK", false);

            case TransactionStatus.Resolved(_, _, _) ->
                new ComplianceClassification("SOX_APPROVED_RESOLUTION", "WORM_7_YEARS_SOX", false);

            case TransactionStatus.Reconciled(_, _) ->
                new ComplianceClassification("STANDARD_SETTLED", "WORM_7_YEARS_SOX", false);

            case TransactionStatus.UnderReview(_, _) ->
                new ComplianceClassification("ANALYST_IN_PROGRESS", "WORM_5_YEARS_OPS", false);

            case TransactionStatus.Ingested(_),
                 TransactionStatus.Authorized(_, _),
                 TransactionStatus.Captured(_, _) ->
                new ComplianceClassification("LIFECYCLE_TELEMETRY", "WORM_5_YEARS_OPS", false);
        };
    }
}
