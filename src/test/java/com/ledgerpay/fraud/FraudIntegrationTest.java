package com.ledgerpay.fraud;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.payment.Payment;
import com.ledgerpay.payment.PaymentService;
import com.ledgerpay.payment.PaymentStatus;
import com.ledgerpay.wallet.WalletResult;
import com.ledgerpay.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Real thresholds (velocity 3/minute, limit INR 50,000) wired through the real services. */
@SpringBootTest(properties = {
        "ledgerpay.fraud.velocity-max-count=3",
        "ledgerpay.fraud.max-amount=5000000"
})
@ActiveProfiles("test")
class FraudIntegrationTest {

    @Autowired WalletService wallet;
    @Autowired PaymentService payments;
    @Autowired FraudCheckRepository checks;
    @Autowired TestData data;

    @Test
    void velocityRuleDeclinesFourthTransferAndRecordsTheDecision() {
        Account alice = data.fundedAccount("Alice", 100_000);
        Account bob = data.account("Bob");

        for (int i = 0; i < 3; i++) {
            assertThat(wallet.transfer(alice.getId(), bob.getId(), 1_000, "ok").declined()).isFalse();
        }
        WalletResult fourth = wallet.transfer(alice.getId(), bob.getId(), 1_000, "too fast");

        assertThat(fourth.declined()).isTrue();
        assertThat(fourth.fraud().reasons()).anyMatch(r -> r.startsWith("VELOCITY"));
        assertThat(data.balance(bob)).isEqualTo(3_000);
        assertThat(checks.countByAccountIdAndCreatedAtAfter(alice.getId(), java.time.Instant.EPOCH)).isEqualTo(4);
    }

    @Test
    void oversizedPaymentFailsWithoutMovingMoney() {
        Account customer = data.fundedAccount("Big spender", 10_000_000);
        Account merchant = data.account("Store");
        Payment payment = payments.create(merchant.getId(), 6_000_000, "Gold watch");

        Payment result = payments.authorize(payment.getId(), customer.getId());

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.getFailureReason()).contains("AMOUNT_LIMIT");
        assertThat(data.balance(customer)).isEqualTo(10_000_000);
    }
}
