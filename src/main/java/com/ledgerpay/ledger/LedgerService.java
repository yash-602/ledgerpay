package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountRepository;
import com.ledgerpay.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The only way money moves in the system. Every rule of double-entry
 * bookkeeping is enforced here before anything is written.
 */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final JournalTransactionRepository transactions;
    private final LedgerEntryRepository entries;

    public LedgerService(AccountRepository accounts,
                         JournalTransactionRepository transactions,
                         LedgerEntryRepository entries) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
    }

    /**
     * Validates and records a transaction atomically: either the transaction and
     * all of its entries are saved, or (on any exception) nothing is.
     */
    @Transactional
    public JournalTransaction post(String description, List<EntryLine> lines) {
        validateShape(lines);
        Map<UUID, Account> accountsById = loadAccounts(lines);
        validateSingleCurrency(accountsById);

        JournalTransaction txn = new JournalTransaction(description);
        for (EntryLine line : lines) {
            txn.addEntry(accountsById.get(line.accountId()), line.amount());
        }
        return transactions.save(txn);
    }

    /** Sum of every entry in the ledger. Anything other than 0 means a bug. */
    @Transactional(readOnly = true)
    public long ledgerTotal() {
        return entries.sumAll();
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
            // addExact throws instead of silently wrapping around on overflow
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

    private Map<UUID, Account> loadAccounts(List<EntryLine> lines) {
        Set<UUID> ids = lines.stream().map(EntryLine::accountId).collect(Collectors.toSet());
        Map<UUID, Account> found = accounts.findAllById(ids).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));

        for (UUID id : ids) {
            if (!found.containsKey(id)) {
                throw new NotFoundException("Account not found: " + id);
            }
        }
        return found;
    }

    private void validateSingleCurrency(Map<UUID, Account> accountsById) {
        long currencies = accountsById.values().stream().map(Account::getCurrency).distinct().count();
        if (currencies > 1) {
            throw new InvalidTransactionException("All accounts in a transaction must use the same currency");
        }
    }
}
