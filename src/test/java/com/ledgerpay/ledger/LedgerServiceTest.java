package com.ledgerpay.ledger;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.common.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class LedgerServiceTest {

    @Autowired LedgerService ledger;
    @Autowired AccountService accountService;
    @Autowired SystemAccounts systemAccounts;
    @Autowired LedgerEntryRepository entries;
    @Autowired TestData data;

    Account bank;
    Account alice;
    Account bob;

    @BeforeEach
    void setUp() {
        bank = systemAccounts.get(SystemAccounts.EXTERNAL_BANK, "INR");
        alice = data.account("Alice");
        bob = data.account("Bob");
    }

    @Test
    void depositMovesMoneyFromExternalBankToUserAndUpdatesCachedBalance() {
        long bankBefore = data.balance(bank);

        ledger.post("Alice tops up INR 1000", List.of(
                new EntryLine(bank.getId(), -100_000),
                new EntryLine(alice.getId(), 100_000)));

        assertThat(data.balance(alice)).isEqualTo(100_000);
        assertThat(data.balance(bank)).isEqualTo(bankBefore - 100_000);
        assertThat(entries.sumByAccountId(alice.getId())).isEqualTo(100_000);
    }

    @Test
    void transactionCanHaveMoreThanTwoEntries() {
        Account fees = systemAccounts.get(SystemAccounts.FEES_REVENUE, "INR");
        ledger.post("top up", List.of(new EntryLine(bank.getId(), -50_000), new EntryLine(alice.getId(), 50_000)));

        ledger.post("Alice pays Bob 500, platform keeps 10", List.of(
                new EntryLine(alice.getId(), -50_000),
                new EntryLine(bob.getId(), 49_000),
                new EntryLine(fees.getId(), 1_000)));

        assertThat(data.balance(alice)).isZero();
        assertThat(data.balance(bob)).isEqualTo(49_000);
    }

    @Test
    void userAccountCannotGoNegative() {
        ledger.post("top up", List.of(new EntryLine(bank.getId(), -10_000), new EntryLine(alice.getId(), 10_000)));

        assertThatThrownBy(() -> ledger.post("overdraw", List.of(
                new EntryLine(alice.getId(), -10_001),
                new EntryLine(bob.getId(), 10_001))))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(data.balance(alice)).isEqualTo(10_000);
        assertThat(data.balance(bob)).isZero();
    }

    @Test
    void systemAccountsMayGoNegative() {
        long before = data.balance(bank);
        ledger.post("deposit", List.of(new EntryLine(bank.getId(), -1), new EntryLine(alice.getId(), 1)));
        assertThat(data.balance(bank)).isEqualTo(before - 1);
    }

    @Test
    void rejectsUnbalancedTransactionAndWritesNothing() {
        assertThatThrownBy(() -> ledger.post("broken", List.of(
                new EntryLine(bank.getId(), -100_000),
                new EntryLine(alice.getId(), 90_000))))
                .isInstanceOf(InvalidTransactionException.class)
                .hasMessageContaining("sum to zero");

        assertThat(data.balance(alice)).isZero();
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
        assertThat(entries.findUnbalancedTransactionIds()).isEmpty();
    }
}
