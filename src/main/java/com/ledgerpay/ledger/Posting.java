package com.ledgerpay.ledger;

import java.util.List;
import java.util.UUID;

/**
 * Everything needed to record one journal transaction.
 *
 * @param externalReference bank reference for deposits/withdrawals; unique across the ledger
 * @param paymentId         the payment this transaction belongs to, if any
 */
public record Posting(TransactionType type, String description, String externalReference,
                      UUID paymentId, List<EntryLine> lines) {

    public static Posting of(TransactionType type, String description, List<EntryLine> lines) {
        return new Posting(type, description, null, null, lines);
    }

    public Posting withExternalReference(String reference) {
        return new Posting(type, description, reference, paymentId, lines);
    }

    public Posting withPaymentId(UUID id) {
        return new Posting(type, description, externalReference, id, lines);
    }
}
