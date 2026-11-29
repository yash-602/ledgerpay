package com.ledgerpay.reconciliation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ReconciliationDtos {

    private ReconciliationDtos() {
    }

    public record CheckResult(String name, boolean passed, String detail) {
    }

    public record LedgerReport(List<CheckResult> checks) {
    }

    /** One line of a bank statement: reference, type (DEPOSIT/WITHDRAWAL), amount in minor units. */
    public record StatementLine(String reference, String type, long amount) {
    }

    public record AmountMismatch(String reference, long ledgerAmount, long bankAmount) {
    }

    public record BankReport(int matched,
                             List<AmountMismatch> amountMismatches,
                             List<StatementLine> missingInLedger,
                             List<String> missingInBank) {

        public boolean clean() {
            return amountMismatches.isEmpty() && missingInLedger.isEmpty() && missingInBank.isEmpty();
        }
    }

    public record RunResponse(UUID id, ReconciliationRun.Type type, ReconciliationRun.Status status,
                              String summary, Object details, Instant startedAt, Instant finishedAt) {
    }
}
