package com.ledgerpay.demo;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.AccountType;
import com.ledgerpay.payment.Payment;
import com.ledgerpay.payment.PaymentService;
import com.ledgerpay.wallet.WalletService;
import com.ledgerpay.webhook.WebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Creates a small, realistic data set on first start so the live demo is never
 * empty. Does nothing if any customer account already exists.
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "ledgerpay.demo.seed-data", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final AccountRepository accountRepository;
    private final AccountService accounts;
    private final WalletService wallet;
    private final PaymentService payments;
    private final WebhookService webhooks;
    private final String currency;
    private final String publicBaseUrl;

    public DemoDataSeeder(AccountRepository accountRepository, AccountService accounts, WalletService wallet,
                          PaymentService payments, WebhookService webhooks,
                          @Value("${ledgerpay.default-currency}") String currency,
                          @Value("${ledgerpay.public-base-url}") String publicBaseUrl) {
        this.accountRepository = accountRepository;
        this.accounts = accounts;
        this.wallet = wallet;
        this.payments = payments;
        this.webhooks = webhooks;
        this.currency = currency;
        this.publicBaseUrl = publicBaseUrl;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (accountRepository.countByType(AccountType.USER) > 0) {
            return;
        }
        log.info("Seeding demo data");

        Account aarav = accounts.createUserAccount("Aarav Sharma", currency);
        Account diya = accounts.createUserAccount("Diya Patel", currency);
        Account store = accounts.createUserAccount("Chai Point Store (merchant)", currency);

        wallet.deposit(aarav.getId(), 2_500_000, "DEMO-DEP-0001");   // INR 25,000
        wallet.deposit(diya.getId(), 1_200_000, "DEMO-DEP-0002");    // INR 12,000
        wallet.transfer(aarav.getId(), diya.getId(), 150_000, "Dinner split");

        try {
            webhooks.register(store.getId(), publicBaseUrl + "/demo/webhooks/receive");
        } catch (RuntimeException e) {
            log.warn("Skipping demo webhook endpoint: {}", e.getMessage());
        }

        Payment captured = payments.create(store.getId(), 45_000, "Masala chai x 3");
        payments.authorize(captured.getId(), aarav.getId());
        payments.capture(captured.getId());

        Payment held = payments.create(store.getId(), 120_000, "Snack box");
        payments.authorize(held.getId(), diya.getId());

        payments.create(store.getId(), 30_000, "Filter coffee");
    }
}
