package com.ledgerpay;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.wallet.WalletService;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Small helpers for building test fixtures. */
@Component
public class TestData {

    private final AccountService accounts;
    private final WalletService wallet;

    public TestData(AccountService accounts, WalletService wallet) {
        this.accounts = accounts;
        this.wallet = wallet;
    }

    public Account account(String name) {
        return accounts.createUserAccount(name, "INR");
    }

    public Account fundedAccount(String name, long amount) {
        Account account = account(name);
        wallet.deposit(account.getId(), amount, "TEST-" + UUID.randomUUID());
        return account;
    }

    public long balance(Account account) {
        return accounts.get(account.getId()).getBalance();
    }
}
