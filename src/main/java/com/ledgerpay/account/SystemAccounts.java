package com.ledgerpay.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Platform-owned accounts that represent the world outside our ledger.
 * Money never appears from nowhere: a deposit debits EXTERNAL_BANK and credits
 * the user, so the sum of every entry in the ledger always stays exactly zero.
 */
@Component
@Order(0)
public class SystemAccounts implements ApplicationRunner {

    /** Real-world bank money entering (debit) or leaving (credit) the platform. */
    public static final String EXTERNAL_BANK = "EXTERNAL_BANK";

    /** Fees the platform has earned. */
    public static final String FEES_REVENUE = "FEES_REVENUE";

    /** Customer funds reserved by authorized payments that are not captured yet. */
    public static final String PAYMENT_HOLDS = "PAYMENT_HOLDS";

    public static final List<String> ALL = List.of(EXTERNAL_BANK, FEES_REVENUE, PAYMENT_HOLDS);

    private final AccountRepository accounts;
    private final List<String> currencies;

    public SystemAccounts(AccountRepository accounts,
                          @Value("${ledgerpay.supported-currencies}") List<String> currencies) {
        this.accounts = accounts;
        this.currencies = currencies;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (String currency : currencies) {
            for (String code : ALL) {
                accounts.findBySystemCodeAndCurrency(code, currency)
                        .orElseGet(() -> accounts.save(Account.system(code, currency)));
            }
        }
    }

    public Account get(String code, String currency) {
        return accounts.findBySystemCodeAndCurrency(code, currency)
                .orElseThrow(() -> new IllegalStateException("System account missing: " + code + " " + currency));
    }

    public List<String> supportedCurrencies() {
        return currencies;
    }
}
