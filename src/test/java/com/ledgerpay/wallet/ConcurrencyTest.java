package com.ledgerpay.wallet;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.ledger.InsufficientFundsException;
import com.ledgerpay.ledger.LedgerEntryRepository;
import com.ledgerpay.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Many threads hitting the same accounts at the same instant. Without row locks
 * these tests fail: two withdrawals both read balance 5000, both succeed, and
 * the account ends up negative (a "lost update").
 */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyTest {

    @Autowired WalletService wallet;
    @Autowired LedgerService ledger;
    @Autowired LedgerEntryRepository entries;
    @Autowired TestData data;

    @Test
    void concurrentWithdrawalsNeverOverdraw() throws Exception {
        Account account = data.fundedAccount("Shared wallet", 5_000);
        int threads = 10;

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        runConcurrently(threads, () -> {
            try {
                wallet.withdraw(account.getId(), 1_000);
                succeeded.incrementAndGet();
            } catch (InsufficientFundsException e) {
                rejected.incrementAndGet();
            }
            return null;
        });

        assertThat(succeeded.get()).isEqualTo(5);
        assertThat(rejected.get()).isEqualTo(5);
        assertThat(data.balance(account)).isZero();
        assertThat(entries.sumByAccountId(account.getId())).isZero();
    }

    @Test
    void concurrentTransfersInBothDirectionsKeepEveryInvariant() throws Exception {
        List<Account> accounts = List.of(
                data.fundedAccount("A", 100_000),
                data.fundedAccount("B", 100_000),
                data.fundedAccount("C", 100_000));
        long startTotal = 300_000;

        // Transfers go A->B, B->A, B->C, C->A ... at the same time. Without a fixed lock
        // order this is the classic recipe for deadlocks.
        runConcurrently(12, () -> {
            for (int i = 0; i < 25; i++) {
                int from = ThreadLocalRandom.current().nextInt(3);
                int to = (from + 1 + ThreadLocalRandom.current().nextInt(2)) % 3;
                try {
                    wallet.transfer(accounts.get(from).getId(), accounts.get(to).getId(),
                            ThreadLocalRandom.current().nextLong(1, 5_000), "load");
                } catch (InsufficientFundsException ignored) {
                    // allowed: a random transfer can exceed the current balance
                }
            }
            return null;
        });

        long endTotal = 0;
        for (Account a : accounts) {
            long cached = data.balance(a);
            assertThat(cached).isGreaterThanOrEqualTo(0);
            assertThat(cached).isEqualTo(entries.sumByAccountId(a.getId()));
            endTotal += cached;
        }
        assertThat(endTotal).isEqualTo(startTotal);
        assertThat(ledger.ledgerTotal()).isZero();
    }

    /** Starts all tasks at exactly the same moment and rethrows any unexpected failure. */
    private static void runConcurrently(int threads, Callable<Void> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        for (Future<Void> f : futures) {
            f.get();
        }
        pool.shutdown();
    }
}
