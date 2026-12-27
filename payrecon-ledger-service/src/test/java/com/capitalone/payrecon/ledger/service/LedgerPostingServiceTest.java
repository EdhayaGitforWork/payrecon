package com.capitalone.payrecon.ledger.service;

import com.capitalone.payrecon.domain.event.ReconciliationResultEvent;
import com.capitalone.payrecon.domain.model.PaymentRail;
import com.capitalone.payrecon.ledger.domain.JournalEntry;
import com.capitalone.payrecon.ledger.repository.JournalEntryRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerPostingServiceTest {

    @Test
    void recordsBalancedDoubleEntryJournalEntry() {
        JournalEntryRepository repo = (JournalEntryRepository) Proxy.newProxyInstance(
            JournalEntryRepository.class.getClassLoader(),
            new Class<?>[] { JournalEntryRepository.class },
            (proxy, method, args) -> "save".equals(method.getName()) ? args[0] : null
        );

        LedgerPostingService service = new LedgerPostingService(repo);
        ReconciliationResultEvent event = new ReconciliationResultEvent(
            "recon-1", "MERCHANT_ACME", "TXN-500",
            new BigDecimal("1000.00"), new BigDecimal("25.00"), new BigDecimal("975.00"),
            PaymentRail.VISA_BASE_II, Instant.now()
        );

        JournalEntry entry = service.recordReconciledPayment(event);

        assertThat(entry.isBalanced()).isTrue();
        assertThat(entry.getLines()).hasSize(3);
    }
}
