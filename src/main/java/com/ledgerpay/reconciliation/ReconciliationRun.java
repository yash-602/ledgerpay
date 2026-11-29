package com.ledgerpay.reconciliation;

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

/** The stored result of one reconciliation run, kept for audit. */
@Entity
@Immutable
@Table(name = "reconciliation_runs")
public class ReconciliationRun {

    public enum Type { INTERNAL_LEDGER, BANK_STATEMENT }

    public enum Status { PASSED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false, length = 500)
    private String summary;

    /** JSON document with every check and discrepancy. */
    @Column(nullable = false, length = 20000)
    private String details;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at", nullable = false)
    private Instant finishedAt;

    protected ReconciliationRun() {
    }

    ReconciliationRun(Type type, Status status, String summary, String details, Instant startedAt) {
        this.type = type;
        this.status = status;
        this.summary = summary.length() > 500 ? summary.substring(0, 500) : summary;
        this.details = details.length() > 20000 ? details.substring(0, 20000) : details;
        this.startedAt = startedAt;
        this.finishedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public Status getStatus() {
        return status;
    }

    public String getSummary() {
        return summary;
    }

    public String getDetails() {
        return details;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
