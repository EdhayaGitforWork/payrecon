package com.capitalone.payrecon.casemgmt.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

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

    private Double aiConfidenceScore;

    @Column(columnDefinition = "TEXT")
    private String aiRationale;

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

    public void applyAiTriage(double confidenceScore, String rationale, boolean autoResolved) {
        this.aiConfidenceScore = confidenceScore;
        this.aiRationale = rationale;
        if (autoResolved) {
            this.status = CaseStatus.RESOLVED;
            this.resolvedAt = Instant.now();
        } else {
            this.status = CaseStatus.UNDER_REVIEW;
        }
    }

    public void assignToAnalyst(String analystId) {
        this.assignedAnalyst = analystId;
        this.status = CaseStatus.UNDER_REVIEW;
    }

    public void approveResolution(String supervisorId) {
        this.approvedBySupervisor = supervisorId;
        this.status = CaseStatus.RESOLVED;
        this.resolvedAt = Instant.now();
    }

    public String getCaseId() { return caseId; }
    public String getMerchantId() { return merchantId; }
    public String getTransactionReference() { return transactionReference; }
    public BigDecimal getVarianceAmount() { return varianceAmount; }
    public CaseStatus getStatus() { return status; }
    public Double getAiConfidenceScore() { return aiConfidenceScore; }
    public String getAiRationale() { return aiRationale; }
    public String getAssignedAnalyst() { return assignedAnalyst; }
    public String getApprovedBySupervisor() { return approvedBySupervisor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
