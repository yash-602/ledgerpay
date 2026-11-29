package com.ledgerpay.ledger;

import com.ledgerpay.common.BusinessRuleException;

/** A transaction breaks a double-entry rule (unbalanced, too few entries, mixed currency...). */
public class InvalidTransactionException extends BusinessRuleException {

    public InvalidTransactionException(String message) {
        super(message);
    }
}
