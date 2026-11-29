package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.Money;

public class InsufficientFundsException extends BusinessRuleException {

    public InsufficientFundsException(Account account, long requested) {
        super("Insufficient funds in " + account.getName() + " (" + account.getId() + "): balance "
                + Money.format(account.getBalance(), account.getCurrency()) + ", requested "
                + Money.format(requested, account.getCurrency()));
    }
}
