package com.ledgerpay.ledger;

import java.util.UUID;

public record BalanceComparison(UUID accountId, String accountName, long cachedBalance, long ledgerBalance) {

    public boolean matches() {
        return cachedBalance == ledgerBalance;
    }
}
