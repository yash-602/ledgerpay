package com.ledgerpay.payment;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.ledger.InsufficientFundsException;
import com.ledgerpay.ledger.LedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class PaymentServiceTest {

    @Autowired PaymentService payments;
    @Autowired SystemAccounts systemAccounts;
    @Autowired LedgerService ledger;
    @Autowired TestData data;

    Account customer;
    Account merchant;
    Account holds;
    Account fees;

    @BeforeEach
    void setUp() {
        customer = data.fundedAccount("Customer", 100_000);
        merchant = data.account("Merchant");
        holds = systemAccounts.get(SystemAccounts.PAYMENT_HOLDS, "INR");
        fees = systemAccounts.get(SystemAccounts.FEES_REVENUE, "INR");
    }

    @Test
    void authorizeReservesFundsWithoutPayingMerchant() {
        long holdsBefore = data.balance(holds);
        Payment p = payments.create(merchant.getId(), 10_000, "Order 1");

        payments.authorize(p.getId(), customer.getId());

        assertThat(payments.get(p.getId()).getStatus()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(data.balance(customer)).isEqualTo(90_000);
        assertThat(data.balance(holds)).isEqualTo(holdsBefore + 10_000);
        assertThat(data.balance(merchant)).isZero();
    }

    @Test
    void captureMovesHeldFundsToMerchantMinusTwoPercentFee() {
        long feesBefore = data.balance(fees);
        Payment p = payments.create(merchant.getId(), 10_000, "Order 2");
        payments.authorize(p.getId(), customer.getId());

        Payment captured = payments.capture(p.getId());

        assertThat(captured.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(captured.getFeeAmount()).isEqualTo(200);
        assertThat(data.balance(merchant)).isEqualTo(9_800);
        assertThat(data.balance(fees)).isEqualTo(feesBefore + 200);
        assertThat(ledger.forPayment(p.getId())).hasSize(2);
    }

    @Test
    void cancellingAnAuthorizedPaymentReleasesTheHold() {
        Payment p = payments.create(merchant.getId(), 25_000, "Order 3");
        payments.authorize(p.getId(), customer.getId());

        payments.cancel(p.getId());

        assertThat(payments.get(p.getId()).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(data.balance(customer)).isEqualTo(100_000);
    }

    @Test
    void cancellingACreatedPaymentMovesNoMoney() {
        Payment p = payments.create(merchant.getId(), 25_000, "Order 4");
        payments.cancel(p.getId());
        assertThat(ledger.forPayment(p.getId())).isEmpty();
    }

    @Test
    void partialRefundsReturnFeeProportionallyWithoutRoundingDrift() {
        long feesBefore = data.balance(fees);
        Payment p = payments.create(merchant.getId(), 10_001, "Odd amount"); // fee = 200.02 -> 200
        payments.authorize(p.getId(), customer.getId());
        payments.capture(p.getId());

        payments.refund(p.getId(), 3_333);
        Payment afterFirst = payments.get(p.getId());
        assertThat(afterFirst.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);

        payments.refund(p.getId(), 3_333);
        payments.refund(p.getId(), 3_335); // final refund takes whatever fee is left

        Payment done = payments.get(p.getId());
        assertThat(done.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(done.getFeeRefunded()).isEqualTo(done.getFeeAmount());
        assertThat(data.balance(customer)).isEqualTo(100_000);
        assertThat(data.balance(merchant)).isZero();
        assertThat(data.balance(fees)).isEqualTo(feesBefore);
        assertThat(ledger.ledgerTotal()).isZero();
    }

    @Test
    void cannotRefundMoreThanWasCaptured() {
        Payment p = payments.create(merchant.getId(), 10_000, "Order 5");
        payments.authorize(p.getId(), customer.getId());
        payments.capture(p.getId());

        assertThatThrownBy(() -> payments.refund(p.getId(), 10_001)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void illegalTransitionsAreRejected() {
        Payment p = payments.create(merchant.getId(), 10_000, "Order 6");

        assertThatThrownBy(() -> payments.capture(p.getId())).isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> payments.refund(p.getId(), 100)).isInstanceOf(InvalidStateTransitionException.class);

        payments.authorize(p.getId(), customer.getId());
        payments.capture(p.getId());
        assertThatThrownBy(() -> payments.capture(p.getId())).isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> payments.cancel(p.getId())).isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> payments.authorize(p.getId(), customer.getId()))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void authorizationWithoutFundsLeavesPaymentCreated() {
        Account broke = data.account("Broke");
        Payment p = payments.create(merchant.getId(), 10_000, "Order 7");

        assertThatThrownBy(() -> payments.authorize(p.getId(), broke.getId()))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(payments.get(p.getId()).getStatus()).isEqualTo(PaymentStatus.CREATED);
    }

    @Test
    void merchantCannotPayItself() {
        Account both = data.fundedAccount("Both", 50_000);
        Payment p = payments.create(both.getId(), 1_000, "Self");
        assertThatThrownBy(() -> payments.authorize(p.getId(), both.getId())).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void feeRoundsHalfUpInIntegerArithmetic() {
        assertThat(payments.feeFor(10_000)).isEqualTo(200);
        assertThat(payments.feeFor(25)).isEqualTo(1);   // 0.5 -> 1
        assertThat(payments.feeFor(24)).isEqualTo(0);   // 0.48 -> 0
        assertThat(payments.feeFor(1)).isEqualTo(0);
    }

    @Test
    void stateMachineDefinesExactlyTheAllowedMoves() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.AUTHORIZED)).isTrue();
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();
        assertThat(PaymentStatus.AUTHORIZED.canTransitionTo(PaymentStatus.REFUNDED)).isFalse();
        assertThat(PaymentStatus.REFUNDED.isTerminal()).isTrue();
        assertThat(PaymentStatus.FAILED.isTerminal()).isTrue();
    }
}
