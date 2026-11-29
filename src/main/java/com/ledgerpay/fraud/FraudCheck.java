package com.ledgerpay.fraud;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

/** Audit record of every risk decision, approved or not. */
@Entity
@Immutable
@Table(name = "fraud_checks")
public class FraudCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private FraudOperation operation;

    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private FraudDecision decision;

    @Column(nullable = false)
    private int score;

    @Column(nullable = false, length = 1000)
    private String reasons;

    @Column(nullable = false)
    private Instant createdAt;

    protected FraudCheck() {
    }

    FraudCheck(UUID accountId, FraudOperation operation, long amount, FraudAssessment assessment) {
        this.accountId = accountId;
        this.operation = operation;
        this.amount = amount;
        this.decision = assessment.decision();
        this.score = assessment.score();
        String joined = String.join("; ", assessment.reasons());
        this.reasons = joined.length() > 1000 ? joined.substring(0, 1000) : joined;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public FraudOperation getOperation() {
        return operation;
    }

    public long getAmount() {
        return amount;
    }

    public FraudDecision getDecision() {
        return decision;
    }

    public int getScore() {
        return score;
    }

    public String getReasons() {
        return reasons;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
