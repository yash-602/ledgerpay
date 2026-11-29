package com.ledgerpay.ledger;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class LedgerServiceTest {

    @Autowired
    LedgerService ledger;

    @Autowired
    AccountService accountService;

    @Autowired
    SystemAccounts systemAccounts;

    Account bank;
    Account alice;
    Account bob;

    @BeforeEach
    void setUp() {
        bank = systemAccounts.get(SystemAccounts.EXTERNAL_BANK);
        alice = accountService.createUserAccount("Alice", "INR");
        bob = accountService.createUserAccount("Bob", "INR");
    }

    @Test
    void topUpMovesMoneyFromExternalBankToUser() {
        long bankBefore = accountService.getBalance(bank.getId());

        ledger.post("Alice tops up INR 1000", List.of(
                new EntryLine(bank.getId(), -100_000),
                new EntryLine(alice.getId(), 100_000)));

        assertThat(accountService.getBalance(alice.getId())).isEqualTo(100_000);
        assertThat(accountService.getBalance(bank.getId())).isEqualTo(bankBefore - 100_000);
    }

    @Test
    void transactionCanHaveMoreThanTwoEntries() {
        Account fees = systemAccounts.get(SystemAccounts.FEES_REVENUE);
        ledger.post("top up", List.of(new EntryLine(bank.getId(), -50_000), new EntryLine(alice.getId(), 50_000)));

        ledger.post("Alice pays Bob 500, platform keeps 10", List.of(
                new EntryLine(alice.getId(), -50_000),
                new EntryLine(bob.getId(), 49_000),
                new EntryLine(fees.getId(), 1_000)));

        assertThat(accountService.getBalance(alice.getId())).isZero();
        assertThat(accountService.getBalance(bob.getId())).isEqualTo(49_000);
    }

    @Test
    void rejectsUnbalancedTransactionAndWritesNothing() {
        assertThatThrownBy(() -> ledger.post("broken", List.of(
                new EntryLine(bank.getId(), -100_000),
                new EntryLine(alice.getId(), 90_000))))
                .isInstanceOf(InvalidTransactionException.class)
                .hasMessageContaining("sum to zero");

        assertThat(accountService.getBalance(alice.getId())).isZero();
    }

    @Test
    void rejectsSingleEntry() {
        assertThatThrownBy(() -> ledger.post("one-sided", List.of(new EntryLine(alice.getId(), 100))))
                .isInstanceOf(InvalidTransactionException.class);
    }

    @Test
    void rejectsZeroAmount() {
        assertThatThrownBy(() -> ledger.post("zero", List.of(
                new EntryLine(alice.getId(), 0),
                new EntryLine(bob.getId(), 0))))
                .isInstanceOf(InvalidTransactionException.class)
                .hasMessageContaining("non-zero");
    }

    @Test
    void rejectsSameAccountTwice() {
        assertThatThrownBy(() -> ledger.post("self", List.of(
                new EntryLine(alice.getId(), -100),
                new EntryLine(alice.getId(), 100))))
                .isInstanceOf(InvalidTransactionException.class);
    }

    @Test
    void rejectsOverflow() {
        assertThatThrownBy(() -> ledger.post("overflow", List.of(
                new EntryLine(alice.getId(), Long.MAX_VALUE),
                new EntryLine(bob.getId(), Long.MAX_VALUE),
                new EntryLine(bank.getId(), 2))))
                .isInstanceOf(InvalidTransactionException.class)
                .hasMessageContaining("overflow");
    }

    @Test
    void rejectsUnknownAccount() {
        assertThatThrownBy(() -> ledger.post("ghost", List.of(
                new EntryLine(alice.getId(), -100),
                new EntryLine(UUID.randomUUID(), 100))))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectsMixedCurrencies() {
        Account usd = accountService.createUserAccount("Carol USD", "USD");
        assertThatThrownBy(() -> ledger.post("fx", List.of(
                new EntryLine(alice.getId(), -100),
                new EntryLine(usd.getId(), 100))))
                .isInstanceOf(InvalidTransactionException.class)
                .hasMessageContaining("currency");
    }

    @Test
    void ledgerAlwaysSumsToZero() {
        ledger.post("t1", List.of(new EntryLine(bank.getId(), -70_000), new EntryLine(alice.getId(), 70_000)));
        ledger.post("t2", List.of(new EntryLine(alice.getId(), -25_000), new EntryLine(bob.getId(), 25_000)));
        ledger.post("t3", List.of(new EntryLine(bob.getId(), -5_000), new EntryLine(bank.getId(), 5_000)));

        assertThat(ledger.ledgerTotal()).isZero();
    }
}
