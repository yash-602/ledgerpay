package com.ledgerpay.payment;

import com.ledgerpay.common.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * A merchant's request to be paid. The entity only changes state through the
 * methods below, and each one checks the transition is allowed first.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_account_id", nullable = false)
    private UUID merchantAccountId;

    @Column(name = "customer_account_id")
    private UUID customerAccountId;

    @Column(nullable = false)
    private long amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PaymentStatus status;

    @Column(name = "fee_amount", nullable = false)
    private long feeAmount;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    @Column(name = "fee_refunded", nullable = false)
    private long feeRefunded;

    @Column(nullable = false)
    private String description;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * Optimistic locking: every UPDATE includes "WHERE version = ?". If two requests
     * load the same payment and both try to change it, only the first one succeeds;
     * the second gets an exception and its whole transaction (ledger entries included)
     * rolls back.
     */
    @Version
    private long version;

    protected Payment() {
    }

    Payment(UUID merchantAccountId, long amount, String currency, String description) {
        this.merchantAccountId = merchantAccountId;
        this.amount = amount;
        this.currency = currency;
        this.description = description;
        this.status = PaymentStatus.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    void authorize(UUID customerAccountId) {
        moveTo(PaymentStatus.AUTHORIZED);
        this.customerAccountId = customerAccountId;
    }

    void fail(UUID customerAccountId, String reason) {
        moveTo(PaymentStatus.FAILED);
        this.customerAccountId = customerAccountId;
        this.failureReason = reason.length() > 500 ? reason.substring(0, 500) : reason;
    }

    void capture(long fee) {
        moveTo(PaymentStatus.CAPTURED);
        this.feeAmount = fee;
    }

    void cancel() {
        moveTo(PaymentStatus.CANCELLED);
    }

    void refund(long refund, long feeShare) {
        if (refund <= 0 || refund > refundableAmount()) {
            throw new BusinessRuleException("Refund must be between 1 and " + refundableAmount());
        }
        long totalRefunded = refundedAmount + refund;
        moveTo(totalRefunded == amount ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
        this.refundedAmount = totalRefunded;
        this.feeRefunded += feeShare;
    }

    void requireStatus(PaymentStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new InvalidStateTransitionException(id, status, next);
        }
    }

    private void moveTo(PaymentStatus next) {
        requireStatus(next);
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public long refundableAmount() {
        return amount - refundedAmount;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantAccountId() {
        return merchantAccountId;
    }

    public UUID getCustomerAccountId() {
        return customerAccountId;
    }

    public long getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public long getFeeAmount() {
        return feeAmount;
    }

    public long getRefundedAmount() {
        return refundedAmount;
    }

    public long getFeeRefunded() {
        return feeRefunded;
    }

    public String getDescription() {
        return description;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
