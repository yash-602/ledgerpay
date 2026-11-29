package com.ledgerpay.ledger;

/** Thrown when a transaction breaks a ledger rule (unbalanced, too few entries, mixed currency...). */
public class InvalidTransactionException extends RuntimeException {

    public InvalidTransactionException(String message) {
        super(message);
    }
}
