package com.ledgerpay.idempotency;

import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdempotencyApiTest {

    @Autowired MockMvc mvc;
    @Autowired TestData data;

    @Test
    void retryWithSameKeyReplaysResponseAndMovesMoneyOnce() throws Exception {
        Account alice = data.fundedAccount("Alice", 100_000);
        Account bob = data.account("Bob");
        String key = UUID.randomUUID().toString();
        String body = transferBody(alice, bob, 30_000);

        MvcResult first = mvc.perform(transfer(key, body))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyService.REPLAYED_HEADER, "false"))
                .andReturn();
        MvcResult second = mvc.perform(transfer(key, body))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyService.REPLAYED_HEADER, "true"))
                .andReturn();

        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(data.balance(alice)).isEqualTo(70_000);
        assertThat(data.balance(bob)).isEqualTo(30_000);
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() throws Exception {
        Account alice = data.fundedAccount("Alice", 100_000);
        Account bob = data.account("Bob");
        String key = UUID.randomUUID().toString();

        mvc.perform(transfer(key, transferBody(alice, bob, 1_000))).andExpect(status().isCreated());
        mvc.perform(transfer(key, transferBody(alice, bob, 2_000))).andExpect(status().isUnprocessableEntity());

        assertThat(data.balance(bob)).isEqualTo(1_000);
    }

    @Test
    void missingKeyIsRejected() throws Exception {
        Account alice = data.fundedAccount("Alice", 100_000);
        Account bob = data.account("Bob");

        mvc.perform(post("/api/wallet/transfers").contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(alice, bob, 1_000)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void failedRequestCanBeRetriedWithSameKey() throws Exception {
        Account alice = data.account("Alice");
        Account bob = data.account("Bob");
        String key = UUID.randomUUID().toString();
        String body = transferBody(alice, bob, 5_000);

        // No funds yet: rejected, and nothing (not even the key) is stored.
        mvc.perform(transfer(key, body)).andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/wallet/deposits").header(IdempotencyService.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accountId": "%s", "amount": 10000, "bankReference": "%s"}
                                """.formatted(alice.getId(), "BANK-" + UUID.randomUUID())))
                .andExpect(status().isCreated());

        mvc.perform(transfer(key, body))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyService.REPLAYED_HEADER, "false"));
        assertThat(data.balance(bob)).isEqualTo(5_000);
    }

    @Test
    void concurrentDuplicatesMoveMoneyExactlyOnce() throws Exception {
        Account alice = data.fundedAccount("Alice", 100_000);
        Account bob = data.account("Bob");
        String key = UUID.randomUUID().toString();
        String body = transferBody(alice, bob, 10_000);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return mvc.perform(transfer(key, body)).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        for (Future<Integer> f : results) {
            // 201 = executed or replayed; 409 = arrived while the first was still in flight
            assertThat(f.get()).isIn(201, 409);
        }
        pool.shutdown();

        assertThat(data.balance(bob)).isEqualTo(10_000);
        assertThat(data.balance(alice)).isEqualTo(90_000);
    }

    private static org.springframework.test.web.servlet.RequestBuilder transfer(String key, String body) {
        return post("/api/wallet/transfers")
                .header(IdempotencyService.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String transferBody(Account from, Account to, long amount) {
        return """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": %d, "note": "test"}
                """.formatted(from.getId(), to.getId(), amount);
    }
}
