package com.ledgerpay.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    /** Balance of an account = sum of all its entries. COALESCE turns "no rows" into 0. */
    @Query("select coalesce(sum(e.amount), 0) from LedgerEntry e where e.account.id = :accountId")
    long sumByAccountId(@Param("accountId") UUID accountId);

    /** The ledger invariant: this must always return 0. */
    @Query("select coalesce(sum(e.amount), 0) from LedgerEntry e")
    long sumAll();
}
