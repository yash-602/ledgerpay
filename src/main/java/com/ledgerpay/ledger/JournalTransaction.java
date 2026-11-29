package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * One business event that moves money, e.g. "Alice pays Bob 500".
 * It groups two or more {@link LedgerEntry} rows whose amounts sum to zero.
 *
 * Marked @Immutable: once written, Hibernate will never issue an UPDATE for it.
 * Mistakes are corrected by posting a new reversing transaction, never by editing.
 */
@Entity
@Immutable
@Table(name = "journal_transactions")
public class JournalTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.PERSIST)
    private List<LedgerEntry> entries = new ArrayList<>();

    protected JournalTransaction() {
        // required by JPA
    }

    JournalTransaction(String description) {
        this.description = description;
        this.createdAt = Instant.now();
    }

    void addEntry(Account account, long amount) {
        entries.add(new LedgerEntry(this, account, amount, createdAt));
    }

    public UUID getId() {
        return id;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<LedgerEntry> getEntries() {
        return Collections.unmodifiableList(entries);
    }
}
