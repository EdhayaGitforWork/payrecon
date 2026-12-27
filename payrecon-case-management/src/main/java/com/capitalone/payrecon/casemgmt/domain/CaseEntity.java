package com.capitalone.payrecon.casemgmt.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Entity
@Table(name = "reconciliation_cases")
public class CaseEntity {

    public enum CaseStatus {
        FLAGGED,
        AUTO_TRIAGED,
        UNDER_REVIEW,
        PENDING_SUPERVISOR_APPROVAL,
        RESOLVED
    }

    @Id
    private String caseId;

    @Column(nullable = false)
    private String merchantId;

    @Column(nullable = false)
    private String transactionReference;

    @Column(nullable = false, precision = 18, scale = 4)
    private BigDecimal varianceAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CaseStatus status;

    private String recommendedAction;

    private Double aiConfidenceScore;

    @Column(columnDefinition = "TEXT")
    private String aiRationale;

    @Column(columnDefinition = "TEXT")
    private String evidenceCitationsJoined;

    private boolean requiresSupervisorApproval;

    private String assignedAnalyst;
    private String approvedBySupervisor;

    private Instant createdAt;
    private Instant resolvedAt;

    public CaseEntity() {}

    public CaseEntity(String caseId, String merchantId, String transactionReference, BigDecimal varianceAmount) {
        this.caseId = caseId;
        this.merchantId = merchantId;
        this.transactionReference = transactionReference;
        this.varianceAmount = varianceAmount;
        this.status = CaseStatus.FLAGGED;
        this.createdAt = Instant.now();
    }

    public void applyAiTriage(
        String recommendedAction,
        double confidenceScore,
        String rationale,
        List<String> citations,
        boolean requiresSupervisorApproval,
        boolean autoResolved
    ) {
        this.recommendedAction = recommendedAction;
        this.aiConfidenceScore = confidenceScore;
        this.aiRationale = rationale;
        this.evidenceCitationsJoined = citations == null ? "" : String.join(" || ", citations);
        this.requiresSupervisorApproval = requiresSupervisorApproval;
        if (autoResolved) {
            this.status = CaseStatus.RESOLVED;
            this.resolvedAt = Instant.now();
            this.approvedBySupervisor = "AI_AUTONOMOUS_POLICY";
        } else {
            this.status = CaseStatus.UNDER_REVIEW;
        }
    }

    public void assignToAnalyst(String analystId) {
        if (this.status == CaseStatus.RESOLVED) {
            throw new IllegalStateException("Cannot assign an already resolved case: " + caseId);
        }
        this.assignedAnalyst = analystId;
        this.status = CaseStatus.UNDER_REVIEW;
    }

    public void requestSupervisorApproval(String analystId) {
        if (this.status == CaseStatus.RESOLVED) {
            throw new IllegalStateException("Case is already resolved: " + caseId);
        }
        this.assignedAnalyst = analystId;
        this.requiresSupervisorApproval = true;
        this.status = CaseStatus.PENDING_SUPERVISOR_APPROVAL;
    }

    public void approveResolution(String supervisorId) {
        if (this.status == CaseStatus.FLAGGED) {
            throw new IllegalStateException("Case must be triaged or reviewed before resolution: " + caseId);
        }
        this.approvedBySupervisor = supervisorId;
        this.status = CaseStatus.RESOLVED;
        this.resolvedAt = Instant.now();
    }

    public List<String> getEvidenceCitations() {
        if (evidenceCitationsJoined == null || evidenceCitationsJoined.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.asList(evidenceCitationsJoined.split(" \\|\\| "));
    }

    public String getCaseId() { return caseId; }
    public String getMerchantId() { return merchantId; }
    public String getTransactionReference() { return transactionReference; }
    public BigDecimal getVarianceAmount() { return varianceAmount; }
    public CaseStatus getStatus() { return status; }
    public String getRecommendedAction() { return recommendedAction; }
    public Double getAiConfidenceScore() { return aiConfidenceScore; }
    public String getAiRationale() { return aiRationale; }
    public boolean isRequiresSupervisorApproval() { return requiresSupervisorApproval; }
    public String getAssignedAnalyst() { return assignedAnalyst; }
    public String getApprovedBySupervisor() { return approvedBySupervisor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
