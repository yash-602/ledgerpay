package com.ledgerpay.account;

import com.ledgerpay.common.NotFoundException;
import com.ledgerpay.ledger.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;

    public AccountService(AccountRepository accounts, LedgerEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    /** Only USER accounts can be created through the API; SYSTEM accounts are created at startup. */
    @Transactional
    public Account createUserAccount(String name, String currency) {
        return accounts.save(new Account(name, AccountType.USER, currency));
    }

    @Transactional(readOnly = true)
    public Account get(UUID id) {
        return accounts.findById(id)
                .orElseThrow(() -> new NotFoundException("Account not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Account> list() {
        return accounts.findAll();
    }

    /** Balance in minor units, derived from the ledger rather than read from a column. */
    @Transactional(readOnly = true)
    public long getBalance(UUID id) {
        get(id); // 404 if the account doesn't exist, instead of silently returning 0
        return entries.sumByAccountId(id);
    }
}
