package com.capitalone.payrecon.casemgmt.ai.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Spring beans exposed as LLM Tools (@Tool) for the Case Triage Agent.
 * Allows GPT-4o to dynamically query operational databases during reasoning.
 */
@Component
public class CaseTriageTools {

    public record MerchantContractInfo(
        String merchantId,
        String tier,
        double negotiatedFeeRate,
        double maxDisputeThreshold,
        boolean allowPennyBreakAutoWaiver
    ) {}

    public record LedgerAuditBreakdown(
        String transactionRef,
        String status,
        double capturedAmount,
        double clearingSettledAmount,
        double variance
    ) {}

    @Tool(description = "Retrieve negotiated interchange fee tiers and contract terms for a specific merchant.")
    public MerchantContractInfo getMerchantContract(String merchantId) {
        // In production, queries payrecon-merchant-service via gRPC / REST
        return new MerchantContractInfo(
            merchantId,
            "TIER_1_ENTERPRISE",
            0.0215, // 2.15% negotiated rate
            0.01,   // 1% max dispute threshold
            true    // permits automated waiver for variance < $1.00
        );
    }

    @Tool(description = "Retrieve raw double-entry ledger postings and variance calculations for an un-reconciled transaction.")
    public LedgerAuditBreakdown getLedgerAuditBreakdown(String transactionRef) {
        // In production, queries payrecon-ledger-service
        return new LedgerAuditBreakdown(
            transactionRef,
            "BREAK_DETECTED",
            1000.00,
            997.50,
            2.50
        );
    }
}
