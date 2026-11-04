package com.capitalone.payrecon.ledger.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "journal_entries")
public class JournalEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String transactionReference;

    @Column(nullable = false)
    private String merchantId;

    @Column(nullable = false)
    private Instant postedAt;

    @OneToMany(mappedBy = "journalEntry", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<PostingLine> lines = new ArrayList<>();

    public JournalEntry() {}

    public JournalEntry(String transactionReference, String merchantId) {
        this.transactionReference = transactionReference;
        this.merchantId = merchantId;
        this.postedAt = Instant.now();
    }

    public void addPostingLine(String accountNumber, BigDecimal amount, EntryType type) {
        PostingLine line = new PostingLine(this, accountNumber, amount, type);
        this.lines.add(line);
    }

    /**
     * SOX 404 Invariant: Sum of Debits MUST equal Sum of Credits.
     */
    public boolean isBalanced() {
        BigDecimal totalDebits = lines.stream()
            .filter(l -> l.getType() == EntryType.DEBIT)
            .map(PostingLine::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalCredits = lines.stream()
            .filter(l -> l.getType() == EntryType.CREDIT)
            .map(PostingLine::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return totalDebits.compareTo(totalCredits) == 0;
    }

    public Long getId() { return id; }
    public String getTransactionReference() { return transactionReference; }
    public String getMerchantId() { return merchantId; }
    public Instant getPostedAt() { return postedAt; }
    public List<PostingLine> getLines() { return lines; }
}
