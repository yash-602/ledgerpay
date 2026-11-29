package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * Marked @Immutable: Hibernate never issues an UPDATE for it.
 * Mistakes are corrected by posting a new reversing transaction, never by editing.
 */
@Entity
@Immutable
@Table(name = "journal_transactions")
public class JournalTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TransactionType type;

    @Column(nullable = false)
    private String description;

    @Column(name = "external_reference", length = 100)
    private String externalReference;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.PERSIST)
    private List<LedgerEntry> entries = new ArrayList<>();

    protected JournalTransaction() {
    }

    JournalTransaction(Posting posting) {
        this.type = posting.type();
        this.description = posting.description();
        this.externalReference = posting.externalReference();
        this.paymentId = posting.paymentId();
        this.createdAt = Instant.now();
    }

    void addEntry(Account account, long amount) {
        entries.add(new LedgerEntry(this, account, amount, createdAt));
    }

    public UUID getId() {
        return id;
    }

    public TransactionType getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<LedgerEntry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    /** Total amount moved = sum of the positive (credit) side. */
    public long getAmount() {
        return entries.stream().mapToLong(LedgerEntry::getAmount).filter(a -> a > 0).sum();
    }
}
