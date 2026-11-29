package com.ledgerpay.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    /** Balance of an account recomputed from scratch = sum of all its entries. */
    @Query("select coalesce(sum(e.amount), 0) from LedgerEntry e where e.account.id = :accountId")
    long sumByAccountId(@Param("accountId") UUID accountId);

    /** The ledger invariant: this must always return 0. */
    @Query("select coalesce(sum(e.amount), 0) from LedgerEntry e")
    long sumAll();

    /** Transactions whose entries do not sum to zero. Must always be empty. */
    @Query("select e.transaction.id from LedgerEntry e group by e.transaction.id having sum(e.amount) <> 0")
    List<UUID> findUnbalancedTransactionIds();

    /** Cached balance column vs. balance recomputed from entries, for every account. */
    @Query("""
            select new com.ledgerpay.ledger.BalanceComparison(a.id, a.name, a.balance, coalesce(sum(e.amount), 0))
            from Account a left join LedgerEntry e on e.account = a
            group by a.id, a.name, a.balance
            """)
    List<BalanceComparison> compareCachedBalances();

    @EntityGraph(attributePaths = "transaction")
    Page<LedgerEntry> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    /** Most recent debit amounts (as positive numbers) for an account; used by fraud rules. */
    @Query("select -e.amount from LedgerEntry e where e.account.id = :accountId and e.amount < 0 order by e.createdAt desc")
    List<Long> findRecentDebitAmounts(@Param("accountId") UUID accountId, Pageable pageable);
}
