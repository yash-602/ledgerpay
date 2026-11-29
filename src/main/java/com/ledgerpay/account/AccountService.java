package com.ledgerpay.account;

import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final SystemAccounts systemAccounts;

    public AccountService(AccountRepository accounts, SystemAccounts systemAccounts) {
        this.accounts = accounts;
        this.systemAccounts = systemAccounts;
    }

    /** Only USER accounts can be created through the API; SYSTEM accounts are created at startup. */
    @Transactional
    public Account createUserAccount(String name, String currency) {
        if (!systemAccounts.supportedCurrencies().contains(currency)) {
            throw new BusinessRuleException("Unsupported currency " + currency
                    + ". Supported: " + String.join(", ", systemAccounts.supportedCurrencies()));
        }
        return accounts.save(Account.user(name.trim(), currency));
    }

    @Transactional(readOnly = true)
    public Account get(UUID id) {
        return accounts.findById(id)
                .orElseThrow(() -> new NotFoundException("Account not found: " + id));
    }

    @Transactional(readOnly = true)
    public Account getUserAccount(UUID id) {
        Account account = get(id);
        if (!account.isUser()) {
            throw new BusinessRuleException("Account " + id + " is a system account");
        }
        return account;
    }

    @Transactional(readOnly = true)
    public List<Account> list() {
        return accounts.findAllByOrderByTypeDescCreatedAtAsc();
    }
}
