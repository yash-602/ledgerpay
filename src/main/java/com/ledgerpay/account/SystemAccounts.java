package com.ledgerpay.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Platform-owned accounts that represent the world outside our ledger.
 *
 * Money can never appear from nowhere: a deposit debits EXTERNAL_BANK and credits
 * the user, so the sum of every entry in the ledger always stays exactly zero.
 */
@Component
public class SystemAccounts implements ApplicationRunner {

    /** Real-world bank money entering (debit) or leaving (credit) the platform. */
    public static final String EXTERNAL_BANK = "EXTERNAL_BANK";

    /** Fees the platform has earned. */
    public static final String FEES_REVENUE = "FEES_REVENUE";

    private final AccountRepository accounts;
    private final String defaultCurrency;

    public SystemAccounts(AccountRepository accounts,
                          @Value("${ledgerpay.default-currency}") String defaultCurrency) {
        this.accounts = accounts;
        this.defaultCurrency = defaultCurrency;
    }

    /** Creates the system accounts on startup if they don't exist yet. */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        ensureExists(EXTERNAL_BANK);
        ensureExists(FEES_REVENUE);
    }

    public Account get(String name) {
        return accounts.findByTypeAndNameAndCurrency(AccountType.SYSTEM, name, defaultCurrency)
                .orElseThrow(() -> new IllegalStateException("System account missing: " + name));
    }

    private void ensureExists(String name) {
        accounts.findByTypeAndNameAndCurrency(AccountType.SYSTEM, name, defaultCurrency)
                .orElseGet(() -> accounts.save(new Account(name, AccountType.SYSTEM, defaultCurrency)));
    }
}
