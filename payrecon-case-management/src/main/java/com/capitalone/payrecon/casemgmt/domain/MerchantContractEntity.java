package com.capitalone.payrecon.casemgmt.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Merchant fee schedule and automated waiver contract rules stored in PostgreSQL.
 * Queried dynamically by the Spring AI @Tool bean during reconciliation break triage.
 */
@Entity
@Table(name = "merchant_contracts")
public class MerchantContractEntity {

    @Id
    private String merchantId;

    @Column(nullable = false)
    private String tier;

    @Column(nullable = false)
    private double negotiatedFeeRate;

    @Column(nullable = false)
    private double maxDisputeThreshold;

    @Column(nullable = false)
    private boolean allowPennyBreakAutoWaiver;

    @Column(nullable = false)
    private double maxAutoWaiverDollars;

    public MerchantContractEntity() {}

    public MerchantContractEntity(
        String merchantId,
        String tier,
        double negotiatedFeeRate,
        double maxDisputeThreshold,
        boolean allowPennyBreakAutoWaiver,
        double maxAutoWaiverDollars
    ) {
        this.merchantId = merchantId;
        this.tier = tier;
        this.negotiatedFeeRate = negotiatedFeeRate;
        this.maxDisputeThreshold = maxDisputeThreshold;
        this.allowPennyBreakAutoWaiver = allowPennyBreakAutoWaiver;
        this.maxAutoWaiverDollars = maxAutoWaiverDollars;
    }

    public String getMerchantId() { return merchantId; }
    public String getTier() { return tier; }
    public double getNegotiatedFeeRate() { return negotiatedFeeRate; }
    public double getMaxDisputeThreshold() { return maxDisputeThreshold; }
    public boolean isAllowPennyBreakAutoWaiver() { return allowPennyBreakAutoWaiver; }
    public double getMaxAutoWaiverDollars() { return maxAutoWaiverDollars; }
}
