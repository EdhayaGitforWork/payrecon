package com.capitalone.payrecon.audit.controller;

import com.capitalone.payrecon.audit.domain.AuditEntry;
import com.capitalone.payrecon.audit.service.WormAuditTrailService;
import com.capitalone.payrecon.audit.service.WormAuditTrailService.ChainVerificationResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * SOX 404 Auditor Read & Hash-Chain Verification API (runs on Virtual Threads).
 */
@RestController
@RequestMapping("/api/v1/audit")
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:5173"})
public class AuditController {

    private final WormAuditTrailService auditTrailService;

    public AuditController(WormAuditTrailService auditTrailService) {
        this.auditTrailService = auditTrailService;
    }

    @GetMapping("/entries")
    public List<AuditEntry> listAllEntries() {
        return auditTrailService.getAllEntries();
    }

    @GetMapping("/merchants/{merchantId}")
    public List<AuditEntry> listMerchantEntries(@PathVariable("merchantId") String merchantId) {
        return auditTrailService.getEntriesForMerchant(merchantId);
    }

    @GetMapping("/verify")
    public ChainVerificationResult verifyChainIntegrity() {
        return auditTrailService.verifyChainIntegrity();
    }
}
