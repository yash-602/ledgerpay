package com.ledgerpay.payment;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.Money;
import com.ledgerpay.common.NotFoundException;
import com.ledgerpay.fraud.FraudAssessment;
import com.ledgerpay.fraud.FraudOperation;
import com.ledgerpay.fraud.FraudService;
import com.ledgerpay.ledger.EntryLine;
import com.ledgerpay.ledger.LedgerService;
import com.ledgerpay.ledger.Posting;
import com.ledgerpay.ledger.TransactionType;
import com.ledgerpay.payment.PaymentDtos.PaymentResponse;
import com.ledgerpay.trace.Trace;
import com.ledgerpay.trace.Trace.Stage;
import com.ledgerpay.webhook.WebhookPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Card-style two-step payments, backed by the ledger:
 *
 *   authorize  customer -> PAYMENT_HOLDS            (funds reserved, merchant not paid yet)
 *   capture    PAYMENT_HOLDS -> merchant + FEES     (merchant paid, platform keeps its fee)
 *   cancel     PAYMENT_HOLDS -> customer            (hold released)
 *   refund     merchant + FEES -> customer          (fee refunded proportionally)
 *
 * Every state change and its ledger posting happen in the same database
 * transaction, together with the webhook event (transactional outbox).
 */
@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final AccountService accounts;
    private final SystemAccounts systemAccounts;
    private final LedgerService ledger;
    private final FraudService fraud;
    private final WebhookPublisher webhooks;
    private final long feeBasisPoints;

    public PaymentService(PaymentRepository payments, AccountService accounts, SystemAccounts systemAccounts,
                          LedgerService ledger, FraudService fraud, WebhookPublisher webhooks,
                          @Value("${ledgerpay.payments.fee-basis-points}") long feeBasisPoints) {
        this.payments = payments;
        this.accounts = accounts;
        this.systemAccounts = systemAccounts;
        this.ledger = ledger;
        this.fraud = fraud;
        this.webhooks = webhooks;
        this.feeBasisPoints = feeBasisPoints;
    }

    @Transactional
    public Payment create(UUID merchantAccountId, long amount, String description) {
        Trace.onTransactionEnd();
        Account merchant = accounts.getUserAccount(merchantAccountId);
        Payment payment = payments.save(new Payment(merchant.getId(), amount, merchant.getCurrency(), description.trim()));
        Trace.step(Stage.STATE, "Payment created: CREATED",
                merchant.getName() + " asks to be paid " + Money.format(amount, merchant.getCurrency())
                        + ". Nothing moves in the ledger yet: there is no customer until authorization.");
        publish(payment, "payment.created");
        return payment;
    }

    @Transactional
    public Payment authorize(UUID paymentId, UUID customerAccountId) {
        Trace.onTransactionEnd();
        Payment payment = get(paymentId);
        require(payment, PaymentStatus.AUTHORIZED);

        Account customer = accounts.getUserAccount(customerAccountId);
        if (customer.getId().equals(payment.getMerchantAccountId())) {
            throw new BusinessRuleException("A merchant cannot pay itself");
        }
        if (!customer.getCurrency().equals(payment.getCurrency())) {
            throw new BusinessRuleException("Customer account currency must be " + payment.getCurrency());
        }

        FraudAssessment risk = fraud.assess(customer.getId(), FraudOperation.PAYMENT, payment.getAmount());
        if (risk.declined()) {
            payment.fail(customer.getId(), "Declined by risk checks: " + String.join("; ", risk.reasons()));
            Trace.step(Stage.STATE, "CREATED → FAILED",
                    "Declined by the risk engine. The decision is committed for the audit trail, but no money moves.");
            publish(payment, "payment.failed");
            return payment;
        }

        Account holds = system(SystemAccounts.PAYMENT_HOLDS, payment);
        ledger.post(Posting.of(TransactionType.PAYMENT_AUTHORIZATION, "Authorize: " + payment.getDescription(), List.of(
                        new EntryLine(customer.getId(), -payment.getAmount()),
                        new EntryLine(holds.getId(), payment.getAmount())))
                .withPaymentId(payment.getId()));

        payment.authorize(customer.getId());
        Trace.step(Stage.STATE, "CREATED → AUTHORIZED",
                "The customer's money now sits in PAYMENT_HOLDS: they can't spend it, but the merchant hasn't been paid yet.");
        publish(payment, "payment.authorized");
        return payment;
    }

    @Transactional
    public Payment capture(UUID paymentId) {
        Trace.onTransactionEnd();
        Payment payment = get(paymentId);
        require(payment, PaymentStatus.CAPTURED);

        long fee = feeFor(payment.getAmount());
        Trace.step(Stage.VALIDATION, "Fee calculated: " + Money.format(fee, payment.getCurrency()),
                "(" + payment.getAmount() + " × " + feeBasisPoints + " + 5000) / 10000 = " + fee
                        + " minor units. Integer basis-point math, rounded half up, no floating point.");
        Account holds = system(SystemAccounts.PAYMENT_HOLDS, payment);
        List<EntryLine> lines = new ArrayList<>();
        lines.add(new EntryLine(holds.getId(), -payment.getAmount()));
        lines.add(new EntryLine(payment.getMerchantAccountId(), payment.getAmount() - fee));
        if (fee > 0) {
            lines.add(new EntryLine(system(SystemAccounts.FEES_REVENUE, payment).getId(), fee));
        }
        ledger.post(Posting.of(TransactionType.PAYMENT_CAPTURE, "Capture: " + payment.getDescription(), lines)
                .withPaymentId(payment.getId()));

        payment.capture(fee);
        Trace.step(Stage.STATE, "AUTHORIZED → CAPTURED", "The hold is released to the merchant, minus the platform fee.");
        publish(payment, "payment.captured");
        return payment;
    }

    @Transactional
    public Payment cancel(UUID paymentId) {
        Trace.onTransactionEnd();
        Payment payment = get(paymentId);
        PaymentStatus from = payment.getStatus();
        require(payment, PaymentStatus.CANCELLED);

        if (from == PaymentStatus.AUTHORIZED) {
            Account holds = system(SystemAccounts.PAYMENT_HOLDS, payment);
            ledger.post(Posting.of(TransactionType.PAYMENT_VOID, "Void: " + payment.getDescription(), List.of(
                            new EntryLine(holds.getId(), -payment.getAmount()),
                            new EntryLine(payment.getCustomerAccountId(), payment.getAmount())))
                    .withPaymentId(payment.getId()));
        }

        payment.cancel();
        Trace.step(Stage.STATE, from + " → CANCELLED", from == PaymentStatus.AUTHORIZED
                ? "The hold went back to the customer."
                : "Nothing had moved yet, so there is nothing to reverse.");
        publish(payment, "payment.cancelled");
        return payment;
    }

    /**
     * Partial refunds are allowed. The platform fee is refunded in proportion, and
     * the final refund takes whatever fee is left, so rounding can never make the
     * refunded fee drift away from the fee that was charged.
     */
    @Transactional
    public Payment refund(UUID paymentId, long amount) {
        Trace.onTransactionEnd();
        Payment payment = get(paymentId);
        PaymentStatus from = payment.getStatus();
        require(payment, PaymentStatus.PARTIALLY_REFUNDED);
        if (amount <= 0 || amount > payment.refundableAmount()) {
            throw new BusinessRuleException("Refund must be between 1 and " + payment.refundableAmount());
        }

        boolean finalRefund = amount == payment.refundableAmount();
        long feeShare = finalRefund
                ? payment.getFeeAmount() - payment.getFeeRefunded()
                : Math.multiplyExact(payment.getFeeAmount(), amount) / payment.getAmount();
        long fromMerchant = amount - feeShare;
        Trace.step(Stage.VALIDATION, "Fee share to return: " + Money.format(feeShare, payment.getCurrency()),
                finalRefund
                        ? "Final refund: returns all remaining fee (" + payment.getFeeAmount() + " - " + payment.getFeeRefunded()
                          + " already returned), so rounding can never leave a paisa behind."
                        : "Proportional: fee × refund / amount = " + payment.getFeeAmount() + " × " + amount + " / "
                          + payment.getAmount() + ", rounded down.");

        List<EntryLine> lines = new ArrayList<>();
        lines.add(new EntryLine(payment.getCustomerAccountId(), amount));
        if (fromMerchant > 0) {
            lines.add(new EntryLine(payment.getMerchantAccountId(), -fromMerchant));
        }
        if (feeShare > 0) {
            lines.add(new EntryLine(system(SystemAccounts.FEES_REVENUE, payment).getId(), -feeShare));
        }
        ledger.post(Posting.of(TransactionType.PAYMENT_REFUND, "Refund: " + payment.getDescription(), lines)
                .withPaymentId(payment.getId()));

        payment.refund(amount, feeShare);
        Trace.step(Stage.STATE, from + " → " + payment.getStatus(),
                Money.format(payment.getRefundedAmount(), payment.getCurrency()) + " of "
                        + Money.format(payment.getAmount(), payment.getCurrency()) + " refunded so far.");
        publish(payment, "payment.refunded");
        return payment;
    }

    @Transactional(readOnly = true)
    public Payment get(UUID id) {
        return payments.findById(id).orElseThrow(() -> new NotFoundException("Payment not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Payment> recent(int limit) {
        return payments.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
    }

    /** fee = amount x basis points / 10,000, rounded half up, in integer arithmetic only. */
    long feeFor(long amount) {
        return (Math.multiplyExact(amount, feeBasisPoints) + 5_000) / 10_000;
    }

    private void require(Payment payment, PaymentStatus next) {
        try {
            payment.requireStatus(next);
            Trace.step(Stage.STATE, "State machine allows " + payment.getStatus() + " → " + next,
                    "Checked against the transition table before touching any money.");
        } catch (InvalidStateTransitionException e) {
            Trace.step(Stage.STATE, "State machine rejects " + payment.getStatus() + " → " + next,
                    "This move is not in the transition table, so the request stops here and nothing changes.");
            throw e;
        }
    }

    private Account system(String code, Payment payment) {
        return systemAccounts.get(code, payment.getCurrency());
    }

    private void publish(Payment payment, String eventType) {
        payments.flush(); // make sure the id and version in the event are final
        webhooks.publish(payment.getMerchantAccountId(), eventType, PaymentResponse.from(payment));
    }
}
