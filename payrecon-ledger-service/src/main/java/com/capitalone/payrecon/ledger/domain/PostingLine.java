package com.capitalone.payrecon.ledger.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "posting_lines")
public class PostingLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "journal_entry_id", nullable = false)
    @JsonIgnore
    private JournalEntry journalEntry;

    @Column(nullable = false)
    private String accountNumber;

    @Column(nullable = false, precision = 18, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EntryType type;

    public PostingLine() {}

    public PostingLine(JournalEntry journalEntry, String accountNumber, BigDecimal amount, EntryType type) {
        this.journalEntry = journalEntry;
        this.accountNumber = accountNumber;
        this.amount = amount;
        this.type = type;
    }

    public Long getId() { return id; }
    public JournalEntry getJournalEntry() { return journalEntry; }
    public String getAccountNumber() { return accountNumber; }
    public BigDecimal getAmount() { return amount; }
    public EntryType getType() { return type; }
}
