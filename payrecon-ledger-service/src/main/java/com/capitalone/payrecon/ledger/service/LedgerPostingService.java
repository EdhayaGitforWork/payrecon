package com.capitalone.payrecon.ledger.service;

import com.capitalone.payrecon.domain.event.ReconciliationResultEvent;
import com.capitalone.payrecon.ledger.domain.EntryType;
import com.capitalone.payrecon.ledger.domain.JournalEntry;
import com.capitalone.payrecon.ledger.repository.JournalEntryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enforces atomic double-entry postings for reconciled payments.
 * Ensures debits == credits before committing to the general ledger.
 */
@Service
public class LedgerPostingService {

    private static final Logger log = LoggerFactory.getLogger(LedgerPostingService.class);

    // Standard Chart of Accounts
    public static final String ACCT_CASH_CLEARING = "1010-CASH-CLEARING";
    public static final String ACCT_MERCHANT_PAYABLE = "2010-MERCHANT-PAYABLE";
    public static final String ACCT_PROCESSING_REVENUE = "4010-PROCESSING-REVENUE";

    private final JournalEntryRepository repository;

    public LedgerPostingService(JournalEntryRepository repository) {
        this.repository = repository;
    }

    @KafkaListener(topics = "payments.reconciled", groupId = "ledger-service-group")
    @Transactional
    public JournalEntry recordReconciledPayment(ReconciliationResultEvent event) {
        log.info("Posting double-entry journal entry for txnRef={}", event.transactionReference());

        JournalEntry entry = new JournalEntry(event.transactionReference(), event.merchantId());

        // 1. Debit Cash Clearing (Asset increases by gross amount)
        entry.addPostingLine(ACCT_CASH_CLEARING, event.grossAmount(), EntryType.DEBIT);

        // 2. Credit Merchant Payable (Liability increases by net payable)
        entry.addPostingLine(ACCT_MERCHANT_PAYABLE, event.netAmount(), EntryType.CREDIT);

        // 3. Credit Processing Revenue (Income recorded for bank fee)
        entry.addPostingLine(ACCT_PROCESSING_REVENUE, event.feeAmount(), EntryType.CREDIT);

        // Validate SOX 404 invariant
        if (!entry.isBalanced()) {
            throw new IllegalStateException("FATAL: Out-of-balance journal entry detected for " + event.transactionReference());
        }

        return repository.save(entry);
    }
}
