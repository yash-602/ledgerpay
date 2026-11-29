package com.ledgerpay.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountType type;

    /** Set only for SYSTEM accounts, e.g. EXTERNAL_BANK. Unique per currency. */
    @Column(name = "system_code", length = 32)
    private String systemCode;

    /** ISO 4217 currency code, e.g. INR. All amounts on this account are in this currency. */
    @Column(nullable = false, length = 3)
    private String currency;

    /**
     * Cached balance in minor units. The ledger entries remain the source of truth:
     * this column is updated in the same database transaction as every entry, and
     * the reconciliation job verifies that it always equals the sum of the entries.
     */
    @Column(nullable = false)
    private long balance;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Account() {
    }

    private Account(String name, AccountType type, String systemCode, String currency) {
        this.name = name;
        this.type = type;
        this.systemCode = systemCode;
        this.currency = currency;
        this.balance = 0;
        this.createdAt = Instant.now();
    }

    public static Account user(String name, String currency) {
        return new Account(name, AccountType.USER, null, currency);
    }

    public static Account system(String systemCode, String currency) {
        return new Account(systemCode, AccountType.SYSTEM, systemCode, currency);
    }

    /** Only the ledger calls this, while it holds a row lock on this account. */
    public void applyEntry(long amount) {
        this.balance = Math.addExact(this.balance, amount);
    }

    public boolean isUser() {
        return type == AccountType.USER;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public AccountType getType() {
        return type;
    }

    public String getSystemCode() {
        return systemCode;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBalance() {
        return balance;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
