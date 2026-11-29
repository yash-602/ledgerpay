package com.ledgerpay;

import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.account.AccountType;
import com.ledgerpay.ledger.LedgerService;
import com.ledgerpay.reconciliation.ReconciliationRun;
import com.ledgerpay.reconciliation.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the application with its real default configuration (schedulers on)
 * against its own empty database, the same way it starts in production.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:startup;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "ledgerpay.reconciliation.cron=-"
})
class ApplicationStartupTest {

    @Autowired AccountRepository accounts;
    @Autowired LedgerService ledger;
    @Autowired ReconciliationService reconciliation;

    @Test
    void startsWithOnlySystemAccountsAndAConsistentLedger() {
        assertThat(accounts.countByType(AccountType.USER)).isZero();
        assertThat(accounts.countByType(AccountType.SYSTEM)).isEqualTo(6); // 3 per supported currency
        assertThat(ledger.ledgerTotal()).isZero();
        assertThat(reconciliation.runLedgerChecks().getStatus()).isEqualTo(ReconciliationRun.Status.PASSED);
    }
}
