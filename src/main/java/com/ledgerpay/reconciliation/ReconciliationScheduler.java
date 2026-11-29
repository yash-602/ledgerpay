package com.ledgerpay.reconciliation;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly ledger self-check, the way real ledgers run end-of-day jobs. */
@Component
public class ReconciliationScheduler {

    private final ReconciliationService reconciliation;

    public ReconciliationScheduler(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Scheduled(cron = "${ledgerpay.reconciliation.cron}")
    public void nightly() {
        reconciliation.runLedgerChecks();
    }
}
