package com.ledgerpay.dashboard;

import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.account.AccountType;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.fraud.FraudCheckRepository;
import com.ledgerpay.fraud.FraudDecision;
import com.ledgerpay.ledger.JournalTransactionRepository;
import com.ledgerpay.ledger.LedgerEntryRepository;
import com.ledgerpay.payment.PaymentRepository;
import com.ledgerpay.payment.PaymentStatus;
import com.ledgerpay.reconciliation.ReconciliationRunRepository;
import com.ledgerpay.webhook.DeliveryStatus;
import com.ledgerpay.webhook.WebhookDeliveryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/** One read-only summary for the frontend's overview page. */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final AccountRepository accounts;
    private final JournalTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final PaymentRepository payments;
    private final WebhookDeliveryRepository deliveries;
    private final FraudCheckRepository fraudChecks;
    private final ReconciliationRunRepository runs;
    private final SystemAccounts systemAccounts;
    private final String currency;

    public DashboardController(AccountRepository accounts, JournalTransactionRepository transactions,
                               LedgerEntryRepository entries, PaymentRepository payments,
                               WebhookDeliveryRepository deliveries, FraudCheckRepository fraudChecks,
                               ReconciliationRunRepository runs, SystemAccounts systemAccounts,
                               @Value("${ledgerpay.default-currency}") String currency) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.payments = payments;
        this.deliveries = deliveries;
        this.fraudChecks = fraudChecks;
        this.runs = runs;
        this.systemAccounts = systemAccounts;
        this.currency = currency;
    }

    public record LastRun(String status, String summary, Instant at) {
    }

    public record DashboardResponse(String currency, long userAccounts, long transactions, long ledgerTotal,
                                    boolean ledgerBalanced, long customerFundsHeld, long paymentHolds,
                                    long feesEarned, Map<PaymentStatus, Long> paymentsByStatus,
                                    Map<DeliveryStatus, Long> webhookDeliveries, long fraudDeclines,
                                    long fraudReviews, LastRun lastReconciliation) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public DashboardResponse summary() {
        long total = entries.sumAll();

        Map<PaymentStatus, Long> byStatus = new EnumMap<>(PaymentStatus.class);
        for (PaymentStatus s : PaymentStatus.values()) {
            byStatus.put(s, payments.countByStatus(s));
        }
        Map<DeliveryStatus, Long> byDelivery = new EnumMap<>(DeliveryStatus.class);
        for (DeliveryStatus s : DeliveryStatus.values()) {
            byDelivery.put(s, deliveries.countByStatus(s));
        }

        // EXTERNAL_BANK is negative by exactly the amount of real money users have deposited and not withdrawn.
        long bank = systemAccounts.get(SystemAccounts.EXTERNAL_BANK, currency).getBalance();
        long holds = systemAccounts.get(SystemAccounts.PAYMENT_HOLDS, currency).getBalance();
        long fees = systemAccounts.get(SystemAccounts.FEES_REVENUE, currency).getBalance();

        LastRun last = runs.findFirstByOrderByStartedAtDesc()
                .map(r -> new LastRun(r.getStatus().name(), r.getSummary(), r.getFinishedAt()))
                .orElse(null);

        return new DashboardResponse(currency, accounts.countByType(AccountType.USER), transactions.count(), total,
                total == 0, -bank, holds, fees, byStatus, byDelivery,
                fraudChecks.countByDecision(FraudDecision.DECLINE), fraudChecks.countByDecision(FraudDecision.REVIEW),
                last);
    }
}
