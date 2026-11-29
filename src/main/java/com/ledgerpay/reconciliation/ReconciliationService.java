package com.ledgerpay.reconciliation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.account.AccountType;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.BadRequestException;
import com.ledgerpay.ledger.BalanceComparison;
import com.ledgerpay.ledger.JournalTransaction;
import com.ledgerpay.ledger.JournalTransactionRepository;
import com.ledgerpay.ledger.LedgerEntryRepository;
import com.ledgerpay.ledger.TransactionType;
import com.ledgerpay.payment.PaymentRepository;
import com.ledgerpay.payment.PaymentStatus;
import com.ledgerpay.reconciliation.ReconciliationDtos.AmountMismatch;
import com.ledgerpay.reconciliation.ReconciliationDtos.BankReport;
import com.ledgerpay.reconciliation.ReconciliationDtos.CheckResult;
import com.ledgerpay.reconciliation.ReconciliationDtos.LedgerReport;
import com.ledgerpay.reconciliation.ReconciliationDtos.StatementLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Two kinds of reconciliation:
 *
 *  1. Internal: does the ledger agree with itself? (zero-sum, every transaction
 *     balanced, cached balances == recomputed balances, holds == authorized payments,
 *     no negative customer balances)
 *  2. External: does the ledger agree with the bank? Compare our DEPOSIT/WITHDRAWAL
 *     transactions against the bank's statement, matched on the bank reference.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final List<TransactionType> BANK_TYPES = List.of(TransactionType.DEPOSIT, TransactionType.WITHDRAWAL);

    private final LedgerEntryRepository entries;
    private final JournalTransactionRepository transactions;
    private final AccountRepository accounts;
    private final PaymentRepository payments;
    private final SystemAccounts systemAccounts;
    private final ReconciliationRunRepository runs;
    private final ObjectMapper json;

    public ReconciliationService(LedgerEntryRepository entries, JournalTransactionRepository transactions,
                                 AccountRepository accounts, PaymentRepository payments, SystemAccounts systemAccounts,
                                 ReconciliationRunRepository runs, ObjectMapper json) {
        this.entries = entries;
        this.transactions = transactions;
        this.accounts = accounts;
        this.payments = payments;
        this.systemAccounts = systemAccounts;
        this.runs = runs;
        this.json = json;
    }

    @Transactional
    public ReconciliationRun runLedgerChecks() {
        Instant started = Instant.now();
        List<CheckResult> checks = new ArrayList<>();

        long total = entries.sumAll();
        checks.add(new CheckResult("ledger_sums_to_zero", total == 0, "Sum of all entries = " + total));

        var unbalanced = entries.findUnbalancedTransactionIds();
        checks.add(new CheckResult("every_transaction_balanced", unbalanced.isEmpty(),
                unbalanced.isEmpty() ? "All transactions sum to zero" : "Unbalanced: " + unbalanced));

        List<BalanceComparison> drift = entries.compareCachedBalances().stream().filter(c -> !c.matches()).toList();
        checks.add(new CheckResult("cached_balances_match_entries", drift.isEmpty(),
                drift.isEmpty() ? "All cached balances match their entries" : "Drift: " + drift));

        for (String currency : systemAccounts.supportedCurrencies()) {
            long holds = systemAccounts.get(SystemAccounts.PAYMENT_HOLDS, currency).getBalance();
            long authorized = payments.sumAmountByStatusAndCurrency(PaymentStatus.AUTHORIZED, currency);
            checks.add(new CheckResult("holds_match_authorized_payments_" + currency, holds == authorized,
                    "PAYMENT_HOLDS = " + holds + ", authorized payments = " + authorized));
        }

        long negative = accounts.countByTypeAndBalanceLessThan(AccountType.USER, 0);
        checks.add(new CheckResult("no_negative_customer_balances", negative == 0, negative + " accounts below zero"));

        long failed = checks.stream().filter(c -> !c.passed()).count();
        ReconciliationRun.Status status = failed == 0 ? ReconciliationRun.Status.PASSED : ReconciliationRun.Status.FAILED;
        String summary = failed == 0
                ? "All " + checks.size() + " ledger checks passed"
                : failed + " of " + checks.size() + " ledger checks failed";
        if (failed > 0) {
            log.error("Reconciliation FAILED: {}", checks);
        }
        return runs.save(new ReconciliationRun(ReconciliationRun.Type.INTERNAL_LEDGER, status, summary,
                toJson(new LedgerReport(checks)), started));
    }

    @Transactional
    public ReconciliationRun reconcileBankStatement(String csv) {
        Instant started = Instant.now();
        List<StatementLine> bankLines = parse(csv);

        Map<String, JournalTransaction> ledgerByRef = new LinkedHashMap<>();
        for (JournalTransaction t : transactions.findByTypeInOrderByCreatedAtAsc(BANK_TYPES)) {
            ledgerByRef.put(t.getExternalReference(), t);
        }

        int matched = 0;
        List<AmountMismatch> mismatches = new ArrayList<>();
        List<StatementLine> missingInLedger = new ArrayList<>();
        Set<String> seenRefs = new HashSet<>();

        for (StatementLine line : bankLines) {
            seenRefs.add(line.reference());
            JournalTransaction t = ledgerByRef.get(line.reference());
            if (t == null || !t.getType().name().equals(line.type())) {
                missingInLedger.add(line);
            } else if (t.getAmount() != line.amount()) {
                mismatches.add(new AmountMismatch(line.reference(), t.getAmount(), line.amount()));
            } else {
                matched++;
            }
        }
        List<String> missingInBank = ledgerByRef.keySet().stream().filter(ref -> !seenRefs.contains(ref)).toList();

        BankReport report = new BankReport(matched, mismatches, missingInLedger, missingInBank);
        ReconciliationRun.Status status = report.clean() ? ReconciliationRun.Status.PASSED : ReconciliationRun.Status.FAILED;
        String summary = String.format("%d matched, %d amount mismatches, %d missing in ledger, %d missing in bank",
                matched, mismatches.size(), missingInLedger.size(), missingInBank.size());
        return runs.save(new ReconciliationRun(ReconciliationRun.Type.BANK_STATEMENT, status, summary,
                toJson(report), started));
    }

    /**
     * Builds a bank statement from our own ledger. With discrepancies=true it also
     * changes one amount, drops one line and adds one unknown line, so the demo can
     * show every kind of mismatch being caught.
     */
    @Transactional(readOnly = true)
    public String sampleStatement(boolean discrepancies) {
        List<JournalTransaction> bank = transactions.findByTypeInOrderByCreatedAtAsc(BANK_TYPES);
        StringBuilder csv = new StringBuilder("reference,type,amount\n");
        for (int i = 0; i < bank.size(); i++) {
            JournalTransaction t = bank.get(i);
            long amount = t.getAmount();
            if (discrepancies && i == 0) {
                amount += 100;
            }
            if (discrepancies && i == 1) {
                continue;
            }
            csv.append(t.getExternalReference()).append(',').append(t.getType()).append(',').append(amount).append('\n');
        }
        if (discrepancies) {
            csv.append("BANK-UNKNOWN-0001,DEPOSIT,250000\n");
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public List<ReconciliationRun> recent(int limit) {
        return runs.findAllByOrderByStartedAtDesc(PageRequest.of(0, limit));
    }

    private static List<StatementLine> parse(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new BadRequestException("Statement is empty");
        }
        List<StatementLine> lines = new ArrayList<>();
        String[] rows = csv.strip().split("\\R");
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i].trim();
            if (row.isEmpty() || (i == 0 && row.toLowerCase().startsWith("reference"))) {
                continue;
            }
            String[] cols = row.split(",");
            if (cols.length != 3) {
                throw new BadRequestException("Line " + (i + 1) + ": expected reference,type,amount");
            }
            String type = cols[1].trim().toUpperCase();
            if (!type.equals("DEPOSIT") && !type.equals("WITHDRAWAL")) {
                throw new BadRequestException("Line " + (i + 1) + ": type must be DEPOSIT or WITHDRAWAL");
            }
            try {
                lines.add(new StatementLine(cols[0].trim(), type, Long.parseLong(cols[2].trim())));
            } catch (NumberFormatException e) {
                throw new BadRequestException("Line " + (i + 1) + ": amount must be an integer in minor units");
            }
        }
        return lines;
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
