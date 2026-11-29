package com.ledgerpay.ledger;

import java.util.UUID;

/** Input to the ledger: "put this signed amount (minor units) on this account". */
public record EntryLine(UUID accountId, long amount) {
}
