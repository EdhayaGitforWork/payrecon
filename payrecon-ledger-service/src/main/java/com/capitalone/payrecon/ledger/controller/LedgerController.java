package com.capitalone.payrecon.ledger.controller;

import com.capitalone.payrecon.ledger.domain.EntryType;
import com.capitalone.payrecon.ledger.domain.JournalEntry;
import com.capitalone.payrecon.ledger.domain.PostingLine;
import com.capitalone.payrecon.ledger.repository.JournalEntryRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Operational read API for double-entry ledger audit lookups.
 * Consumed by payrecon-case-management AI @Tool beans and the React dashboard.
 */
@RestController
@RequestMapping("/api/v1/ledger")
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:5173"})
public class LedgerController {

    private final JournalEntryRepository repository;

    public LedgerController(JournalEntryRepository repository) {
        this.repository = repository;
    }

    public record LedgerAuditResponse(
        String transactionReference,
        String merchantId,
        String status,
        BigDecimal totalDebits,
        BigDecimal totalCredits,
        boolean balanced,
        Instant postedAt
    ) {}

    @GetMapping("/entries/{transactionReference}")
    public ResponseEntity<LedgerAuditResponse> getEntryAudit(@PathVariable("transactionReference") String transactionReference) {
        return repository.findByTransactionReference(transactionReference)
            .map(entry -> ResponseEntity.ok(toAuditResponse(entry)))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/merchants/{merchantId}/entries")
    public List<LedgerAuditResponse> getMerchantEntries(@PathVariable("merchantId") String merchantId) {
        return repository.findByMerchantIdOrderByPostedAtDesc(merchantId)
            .stream()
            .map(this::toAuditResponse)
            .toList();
    }

    private LedgerAuditResponse toAuditResponse(JournalEntry entry) {
        BigDecimal totalDebits = entry.getLines().stream()
            .filter(l -> l.getType() == EntryType.DEBIT)
            .map(PostingLine::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalCredits = entry.getLines().stream()
            .filter(l -> l.getType() == EntryType.CREDIT)
            .map(PostingLine::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new LedgerAuditResponse(
            entry.getTransactionReference(),
            entry.getMerchantId(),
            entry.isBalanced() ? "POSTED_BALANCED" : "OUT_OF_BALANCE",
            totalDebits,
            totalCredits,
            entry.isBalanced(),
            entry.getPostedAt()
        );
    }
}
