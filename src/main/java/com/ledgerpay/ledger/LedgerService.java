package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.common.Money;
import com.ledgerpay.common.NotFoundException;
import com.ledgerpay.trace.Trace;
import com.ledgerpay.trace.Trace.Stage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The only way money moves in the system. Every rule of double-entry
 * bookkeeping is enforced here before anything is written.
 */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final JournalTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final EntityManager entityManager;

    public LedgerService(AccountRepository accounts,
                         JournalTransactionRepository transactions,
                         LedgerEntryRepository entries,
                         EntityManager entityManager) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.entityManager = entityManager;
    }

    /**
     * Validates and records a transaction atomically: the transaction, all of its
     * entries and the cached balance updates are committed together, or not at all.
     */
    @Transactional
    public JournalTransaction post(Posting posting) {
        Trace.onTransactionEnd();
        validateShape(posting.lines());
        Map<UUID, Account> locked = lockAccounts(posting.lines());
        validateSingleCurrency(locked);
        String currency = locked.values().iterator().next().getCurrency();
        Trace.step(Stage.VALIDATION, "Double-entry rules pass",
                posting.lines().size() + " entries, sum = 0, one currency (" + currency + "), no zero amounts, no repeated account.");
        validateSufficientFunds(posting.lines(), locked);

        JournalTransaction txn = new JournalTransaction(posting);
        List<Map<String, Object>> traced = new ArrayList<>();
        for (EntryLine line : posting.lines()) {
            Account account = locked.get(line.accountId());
            long before = account.getBalance();
            txn.addEntry(account, line.amount());
            account.applyEntry(line.amount());
            traced.add(Trace.data("account", account.getName(), "amount", line.amount(),
                    "balanceBefore", before, "balanceAfter", account.getBalance()));
        }
        JournalTransaction saved = transactions.save(txn);
        Trace.step(Stage.LEDGER, "Journal transaction written: " + posting.type(),
                "Inserted " + posting.lines().size() + " immutable ledger entries and updated the cached balances in the same transaction.",
                Trace.data("currency", currency, "entries", traced));
        return saved;
    }

    /** Manual journal entry, e.g. a correction by an operator. */
    @Transactional
    public JournalTransaction post(String description, List<EntryLine> lines) {
        return post(Posting.of(TransactionType.ADJUSTMENT, description, lines));
    }

    @Transactional(readOnly = true)
    public long ledgerTotal() {
        return entries.sumAll();
    }

    @Transactional(readOnly = true)
    public List<JournalTransaction> recent(int limit) {
        List<JournalTransaction> result = transactions.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
        result.forEach(t -> t.getEntries().size()); // load entries while the session is open
        return result;
    }

    @Transactional(readOnly = true)
    public List<JournalTransaction> forPayment(UUID paymentId) {
        List<JournalTransaction> result = transactions.findByPaymentIdOrderByCreatedAtAsc(paymentId);
        result.forEach(t -> t.getEntries().size());
        return result;
    }

    @Transactional(readOnly = true)
    public Page<LedgerEntry> statement(UUID accountId, Pageable pageable) {
        if (!accounts.existsById(accountId)) {
            throw new NotFoundException("Account not found: " + accountId);
        }
        return entries.findByAccountIdOrderByCreatedAtDesc(accountId, pageable);
    }

    private void validateShape(List<EntryLine> lines) {
        if (lines == null || lines.size() < 2) {
            throw new InvalidTransactionException("A transaction needs at least two entries");
        }

        long sum = 0;
        Set<UUID> seen = new HashSet<>();
        for (EntryLine line : lines) {
            if (line.accountId() == null) {
                throw new InvalidTransactionException("Every entry needs an accountId");
            }
            if (line.amount() == 0) {
                throw new InvalidTransactionException("Entry amounts must be non-zero");
            }
            if (!seen.add(line.accountId())) {
                throw new InvalidTransactionException("An account may appear only once per transaction: " + line.accountId());
            }
            try {
                sum = Math.addExact(sum, line.amount());
            } catch (ArithmeticException e) {
                throw new InvalidTransactionException("Entry amounts overflow");
            }
        }

        if (sum != 0) {
            throw new InvalidTransactionException("Entries must sum to zero, but sum to " + sum);
        }
    }

    /**
     * Locks every account row with SELECT ... FOR UPDATE, always in ascending id order.
     * A fixed global lock order means two transactions can never each hold a lock the
     * other is waiting for, which is what causes deadlocks (A->B while B->A).
     *
     * refresh() rather than a locking query: if the caller already loaded this account
     * earlier in the transaction, Hibernate would hand back that cached object with its
     * old balance. refresh(..., PESSIMISTIC_WRITE) re-reads the row while locking it, so
     * the balance we check is the latest committed one.
     */
    private Map<UUID, Account> lockAccounts(List<EntryLine> lines) {
        Set<UUID> ordered = new TreeSet<>();
        lines.forEach(l -> ordered.add(l.accountId()));

        entityManager.flush(); // never let refresh() discard an unflushed change
        Map<UUID, Account> locked = new HashMap<>();
        int position = 1;
        for (UUID id : ordered) {
            Account account = accounts.findById(id)
                    .orElseThrow(() -> new NotFoundException("Account not found: " + id));
            long t0 = System.nanoTime();
            entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);
            double waitedMs = Math.round((System.nanoTime() - t0) / 10_000.0) / 100.0;
            locked.put(id, account);
            Trace.step(Stage.LOCK, "Locked " + account.getName(),
                    "SELECT ... FOR UPDATE, lock " + position++ + " of " + ordered.size() + " (ascending id order). "
                            + "Balance read under the lock: " + Money.format(account.getBalance(), account.getCurrency())
                            + (waitedMs > 20 ? ". Waited " + waitedMs + " ms for another transaction to release this row." : "."),
                    Trace.data("account", account.getName(), "balance", account.getBalance(), "lockWaitMs", waitedMs));
        }
        return locked;
    }

    private void validateSingleCurrency(Map<UUID, Account> accountsById) {
        long currencies = accountsById.values().stream().map(Account::getCurrency).distinct().count();
        if (currencies > 1) {
            throw new InvalidTransactionException("All accounts in a transaction must use the same currency");
        }
    }

    /** USER accounts may never go negative. SYSTEM accounts (e.g. EXTERNAL_BANK) can. */
    private void validateSufficientFunds(List<EntryLine> lines, Map<UUID, Account> locked) {
        for (EntryLine line : lines) {
            Account account = locked.get(line.accountId());
            if (!account.isUser() || line.amount() > 0) {
                continue;
            }
            long after;
            try {
                after = Math.addExact(account.getBalance(), line.amount());
            } catch (ArithmeticException e) {
                throw new InvalidTransactionException("Entry amounts overflow");
            }
            String balance = Money.format(account.getBalance(), account.getCurrency());
            String needed = Money.format(-line.amount(), account.getCurrency());
            if (after < 0) {
                Trace.step(Stage.FUNDS, "Insufficient funds: " + account.getName(),
                        "Balance " + balance + " cannot cover " + needed + ". Customer accounts may never go below zero.");
                throw new InsufficientFundsException(account, -line.amount());
            }
            Trace.step(Stage.FUNDS, "Funds check passed: " + account.getName(),
                    "Balance " + balance + " covers " + needed + ".");
        }
    }
}
