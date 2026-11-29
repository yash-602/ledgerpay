package com.ledgerpay.wallet;

import com.ledgerpay.fraud.FraudAssessment;
import com.ledgerpay.ledger.JournalTransaction;

/**
 * Outcome of a wallet operation. A fraud decline is a normal business outcome,
 * not an error: the decision is committed (for the audit trail), no money moves,
 * and transaction is null.
 */
public record WalletResult(JournalTransaction transaction, FraudAssessment fraud) {

    public boolean declined() {
        return transaction == null;
    }
}
