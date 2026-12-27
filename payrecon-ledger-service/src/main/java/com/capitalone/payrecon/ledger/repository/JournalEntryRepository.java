package com.capitalone.payrecon.ledger.repository;

import com.capitalone.payrecon.ledger.domain.JournalEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {
    Optional<JournalEntry> findByTransactionReference(String transactionReference);
    List<JournalEntry> findByMerchantIdOrderByPostedAtDesc(String merchantId);
}
