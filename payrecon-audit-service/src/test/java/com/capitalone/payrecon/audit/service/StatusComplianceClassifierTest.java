package com.capitalone.payrecon.audit.service;

import com.capitalone.payrecon.domain.model.ReconciliationBreakReason;
import com.capitalone.payrecon.domain.model.TransactionStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StatusComplianceClassifierTest {

    private final StatusComplianceClassifier classifier = new StatusComplianceClassifier();

    @Test
    void classifiesHighScoreFraudAsCriticalAmlWithRegulatoryAlert() {
        var result = classifier.classify(new TransactionStatus.FlaggedFraud(Instant.now(), 0.92, "VELOCITY"));

        assertThat(result.severity()).isEqualTo("CRITICAL_AML_FRAUD");
        assertThat(result.retentionPolicy()).isEqualTo("WORM_7_YEARS_FINCEN");
        assertThat(result.requiresRegulatoryAlert()).isTrue();
    }

    @Test
    void classifiesAiAutonomousResolutionUnderSr117ModelRisk() {
        var result = classifier.classify(new TransactionStatus.Resolved(Instant.now(), "AUTO_WAIVER", "AI_AUTONOMOUS_POLICY"));

        assertThat(result.severity()).isEqualTo("SR_11_7_AI_DECISION");
        assertThat(result.retentionPolicy()).isEqualTo("WORM_7_YEARS_MODEL_RISK");
        assertThat(result.requiresRegulatoryAlert()).isFalse();
    }

    @Test
    void classifiesDuplicateCaptureBreakAsHighControlBreakWithAlert() {
        var result = classifier.classify(
            new TransactionStatus.Mismatched(Instant.now(), ReconciliationBreakReason.DUPLICATE_CAPTURE, "Duplicate")
        );

        assertThat(result.severity()).isEqualTo("HIGH_CONTROL_BREAK");
        assertThat(result.requiresRegulatoryAlert()).isTrue();
    }
}
