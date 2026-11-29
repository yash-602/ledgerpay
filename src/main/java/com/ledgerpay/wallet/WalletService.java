package com.ledgerpay.wallet;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.ConflictException;
import com.ledgerpay.fraud.FraudAssessment;
import com.ledgerpay.fraud.FraudOperation;
import com.ledgerpay.fraud.FraudService;
import com.ledgerpay.ledger.EntryLine;
import com.ledgerpay.ledger.JournalTransaction;
import com.ledgerpay.ledger.JournalTransactionRepository;
import com.ledgerpay.ledger.LedgerService;
import com.ledgerpay.ledger.Posting;
import com.ledgerpay.ledger.TransactionType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Customer-facing money movements. Each method builds a balanced posting and
 * hands it to the ledger, which locks the accounts and enforces every rule.
 */
@Service
public class WalletService {

    private final AccountService accounts;
    private final SystemAccounts systemAccounts;
    private final LedgerService ledger;
    private final FraudService fraud;
    private final JournalTransactionRepository transactions;

    public WalletService(AccountService accounts, SystemAccounts systemAccounts, LedgerService ledger,
                         FraudService fraud, JournalTransactionRepository transactions) {
        this.accounts = accounts;
        this.systemAccounts = systemAccounts;
        this.ledger = ledger;
        this.fraud = fraud;
        this.transactions = transactions;
    }

    /** Money arrives from the user's bank: debit EXTERNAL_BANK, credit the user. */
    @Transactional
    public JournalTransaction deposit(UUID accountId, long amount, String bankReference) {
        requirePositive(amount);
        Account account = accounts.getUserAccount(accountId);
        if (transactions.existsByExternalReference(bankReference)) {
            throw new ConflictException("Bank reference already recorded: " + bankReference);
        }
        Account bank = systemAccounts.get(SystemAccounts.EXTERNAL_BANK, account.getCurrency());

        return ledger.post(Posting.of(TransactionType.DEPOSIT, "Deposit from bank", List.of(
                        new EntryLine(bank.getId(), -amount),
                        new EntryLine(account.getId(), amount)))
                .withExternalReference(bankReference));
    }

    /** Money leaves to the user's bank: debit the user, credit EXTERNAL_BANK. */
    @Transactional
    public WalletResult withdraw(UUID accountId, long amount) {
        requirePositive(amount);
        Account account = accounts.getUserAccount(accountId);

        FraudAssessment risk = fraud.assess(accountId, FraudOperation.WITHDRAWAL, amount);
        if (risk.declined()) {
            return new WalletResult(null, risk);
        }

        Account bank = systemAccounts.get(SystemAccounts.EXTERNAL_BANK, account.getCurrency());
        String reference = "WD-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
        JournalTransaction txn = ledger.post(Posting.of(TransactionType.WITHDRAWAL, "Withdrawal to bank", List.of(
                        new EntryLine(account.getId(), -amount),
                        new EntryLine(bank.getId(), amount)))
                .withExternalReference(reference));
        return new WalletResult(txn, risk);
    }

    /** Peer-to-peer: debit the sender, credit the receiver. */
    @Transactional
    public WalletResult transfer(UUID fromId, UUID toId, long amount, String note) {
        requirePositive(amount);
        if (fromId.equals(toId)) {
            throw new BusinessRuleException("Cannot transfer to the same account");
        }
        Account from = accounts.getUserAccount(fromId);
        Account to = accounts.getUserAccount(toId);
        if (!from.getCurrency().equals(to.getCurrency())) {
            throw new BusinessRuleException("Both accounts must use the same currency");
        }

        FraudAssessment risk = fraud.assess(fromId, FraudOperation.TRANSFER, amount);
        if (risk.declined()) {
            return new WalletResult(null, risk);
        }

        String description = (note == null || note.isBlank()) ? "Transfer" : "Transfer: " + note.trim();
        JournalTransaction txn = ledger.post(Posting.of(TransactionType.TRANSFER, description, List.of(
                new EntryLine(from.getId(), -amount),
                new EntryLine(to.getId(), amount))));
        return new WalletResult(txn, risk);
    }

    private static void requirePositive(long amount) {
        if (amount <= 0) {
            throw new BusinessRuleException("Amount must be positive");
        }
    }
}
