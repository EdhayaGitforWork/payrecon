package com.capitalone.payrecon.casemgmt.ai.tools;

import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import com.capitalone.payrecon.casemgmt.domain.MerchantContractEntity;
import com.capitalone.payrecon.casemgmt.repository.CaseRepository;
import com.capitalone.payrecon.casemgmt.repository.MerchantContractRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Spring beans exposed as LLM Tools (@Tool) for the Case Triage Agent.
 * Dynamically queries PostgreSQL merchant contracts and payrecon-ledger-service REST APIs.
 */
@Component
public class CaseTriageTools {

    private static final Logger log = LoggerFactory.getLogger(CaseTriageTools.class);

    private final MerchantContractRepository merchantContractRepository;
    private final CaseRepository caseRepository;
    private final RestClient ledgerRestClient;

    public CaseTriageTools(
        MerchantContractRepository merchantContractRepository,
        CaseRepository caseRepository,
        RestClient.Builder restClientBuilder,
        @Value("${payrecon.ledger.base-url:http://localhost:8084}") String ledgerBaseUrl
    ) {
        this.merchantContractRepository = merchantContractRepository;
        this.caseRepository = caseRepository;
        this.ledgerRestClient = restClientBuilder.baseUrl(ledgerBaseUrl).build();
    }

    public record MerchantContractInfo(
        String merchantId,
        String tier,
        double negotiatedFeeRate,
        double maxDisputeThreshold,
        boolean allowPennyBreakAutoWaiver,
        double maxAutoWaiverDollars
    ) {}

    public record LedgerAuditResponse(
        String transactionReference,
        String merchantId,
        String status,
        BigDecimal totalDebits,
        BigDecimal totalCredits,
        boolean balanced
    ) {}

    public record LedgerAuditBreakdown(
        String transactionRef,
        String status,
        double totalDebits,
        double totalCredits,
        double openCaseVariance,
        boolean balanced
    ) {}

    @Tool(description = "Retrieve negotiated interchange fee tiers and automated waiver contract terms for a specific merchant from the contract store.")
    public MerchantContractInfo getMerchantContract(String merchantId) {
        return merchantContractRepository.findById(merchantId)
            .map(entity -> new MerchantContractInfo(
                entity.getMerchantId(),
                entity.getTier(),
                entity.getNegotiatedFeeRate(),
                entity.getMaxDisputeThreshold(),
                entity.isAllowPennyBreakAutoWaiver(),
                entity.getMaxAutoWaiverDollars()
            ))
            .orElseGet(() -> {
                log.info("No custom contract found for merchant={}, applying STANDARD_B2B policy", merchantId);
                return new MerchantContractInfo(
                    merchantId,
                    "STANDARD_B2B",
                    0.025,
                    0.015,
                    false,
                    10.00
                );
            });
    }

    @Tool(description = "Retrieve double-entry ledger postings from payrecon-ledger-service and open reconciliation break variance for a transaction reference.")
    public LedgerAuditBreakdown getLedgerAuditBreakdown(String transactionRef) {
        Optional<CaseEntity> openCase = caseRepository.findByTransactionReference(transactionRef);
        double caseVariance = openCase
            .map(c -> c.getVarianceAmount().doubleValue())
            .orElse(0.0);

        try {
            LedgerAuditResponse ledgerResponse = ledgerRestClient.get()
                .uri("/api/v1/ledger/entries/{ref}", transactionRef)
                .retrieve()
                .body(LedgerAuditResponse.class);

            if (ledgerResponse != null) {
                return new LedgerAuditBreakdown(
                    transactionRef,
                    ledgerResponse.status(),
                    ledgerResponse.totalDebits().doubleValue(),
                    ledgerResponse.totalCredits().doubleValue(),
                    caseVariance,
                    ledgerResponse.balanced()
                );
            }
        } catch (Exception ex) {
            log.warn("Ledger lookup unavailable or entry not yet posted for txnRef={}: {}",
                transactionRef, ex.getMessage());
        }

        return new LedgerAuditBreakdown(
            transactionRef,
            openCase.map(c -> "UNPOSTED_" + c.getStatus().name()).orElse("NOT_FOUND_IN_LEDGER"),
            0.0,
            0.0,
            caseVariance,
            false
        );
    }
}
