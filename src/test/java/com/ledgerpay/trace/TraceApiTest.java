package com.ledgerpay.trace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TraceApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestData data;

    @Test
    void untracedRequestsKeepTheirNormalShape() throws Exception {
        Account a = data.fundedAccount("A", 10_000);
        Account b = data.account("B");
        mvc.perform(transfer(UUID.randomUUID().toString(), a, b, 100, false))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transaction").exists())
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void tracedTransferShowsEveryProcessingStageInOrder() throws Exception {
        Account a = data.fundedAccount("A", 10_000);
        Account b = data.account("B");

        JsonNode body = perform(transfer(UUID.randomUUID().toString(), a, b, 2_500, true), 201);

        assertThat(body.at("/result/transaction/type").asText()).isEqualTo("TRANSFER");
        assertThat(stages(body)).containsSubsequence(
                "REQUEST", "IDEMPOTENCY", "IDEMPOTENCY", "FRAUD", "LOCK", "LOCK", "VALIDATION", "FUNDS", "LEDGER", "IDEMPOTENCY", "COMMIT");
        JsonNode ledgerStep = step(body, "LEDGER");
        assertThat(ledgerStep.at("/data/entries/0/amount").asLong()).isEqualTo(-2_500);
        assertThat(ledgerStep.at("/data/entries/0/balanceBefore").asLong()).isEqualTo(10_000);
        assertThat(ledgerStep.at("/data/entries/0/balanceAfter").asLong()).isEqualTo(7_500);
    }

    @Test
    void replayShowsThatNothingRanAgain() throws Exception {
        Account a = data.fundedAccount("A", 10_000);
        Account b = data.account("B");
        String key = UUID.randomUUID().toString();
        perform(transfer(key, a, b, 100, true), 201);

        JsonNode replay = perform(transfer(key, a, b, 100, true), 201);

        assertThat(stages(replay)).containsExactly("REQUEST", "IDEMPOTENCY");
        assertThat(step(replay, "IDEMPOTENCY").get("title").asText()).contains("replaying");
    }

    @Test
    void failedTransferShowsTheRollback() throws Exception {
        Account a = data.fundedAccount("A", 1_000);
        Account b = data.account("B");

        JsonNode body = perform(transfer(UUID.randomUUID().toString(), a, b, 5_000, true), 422);

        assertThat(body.at("/result/title").asText()).isEqualTo("Business rule violated");
        assertThat(stages(body)).containsSubsequence("FUNDS", "ROLLBACK");
        assertThat(stages(body)).doesNotContain("LEDGER", "COMMIT");
    }

    @Test
    void tracedPaymentCaptureShowsFeeStateChangeAndOutbox() throws Exception {
        Account customer = data.fundedAccount("Customer", 50_000);
        Account merchant = data.account("Merchant");
        JsonNode created = perform(post("/api/payments").header("Idempotency-Key", UUID.randomUUID().toString())
                .header("X-Trace", "true").contentType(MediaType.APPLICATION_JSON)
                .content("{\"merchantAccountId\":\"%s\",\"amount\":10000,\"description\":\"Coffee\"}".formatted(merchant.getId())), 201);
        String id = created.at("/result/id").asText();
        assertThat(stages(created)).contains("STATE", "OUTBOX", "COMMIT");

        perform(post("/api/payments/{id}/authorize", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerAccountId\":\"%s\"}".formatted(customer.getId())), 200);
        JsonNode capture = perform(post("/api/payments/{id}/capture", id).header("X-Trace", "true"), 200);

        assertThat(capture.at("/result/status").asText()).isEqualTo("CAPTURED");
        assertThat(titles(capture)).anyMatch(t -> t.startsWith("Fee calculated"))
                .anyMatch(t -> t.equals("AUTHORIZED → CAPTURED"));
        assertThat(stages(capture)).containsSubsequence("LEDGER", "STATE", "OUTBOX", "COMMIT");
    }

    @Test
    void illegalTransitionIsExplained() throws Exception {
        Account merchant = data.account("Merchant");
        JsonNode created = perform(post("/api/payments").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"merchantAccountId\":\"%s\",\"amount\":500,\"description\":\"Tea\"}".formatted(merchant.getId())), 201);

        JsonNode capture = perform(post("/api/payments/{id}/capture", created.get("id").asText()).header("X-Trace", "true"), 409);

        assertThat(titles(capture)).anyMatch(t -> t.contains("rejects CREATED → CAPTURED"));
    }

    private org.springframework.test.web.servlet.RequestBuilder transfer(String key, Account from, Account to, long amount, boolean traced) {
        var builder = post("/api/wallet/transfers").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":%d}".formatted(from.getId(), to.getId(), amount));
        return traced ? builder.header("X-Trace", "true") : builder;
    }

    private JsonNode perform(org.springframework.test.web.servlet.RequestBuilder request, int expectedStatus) throws Exception {
        String body = mvc.perform(request).andExpect(status().is(expectedStatus)).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    private static List<String> stages(JsonNode body) {
        List<String> out = new ArrayList<>();
        body.get("trace").forEach(s -> out.add(s.get("stage").asText()));
        return out;
    }

    private static List<String> titles(JsonNode body) {
        List<String> out = new ArrayList<>();
        body.get("trace").forEach(s -> out.add(s.get("title").asText()));
        return out;
    }

    private static JsonNode step(JsonNode body, String stage) {
        for (JsonNode s : body.get("trace")) {
            if (s.get("stage").asText().equals(stage)) {
                return s;
            }
        }
        throw new AssertionError("No " + stage + " step in " + body.get("trace"));
    }
}
