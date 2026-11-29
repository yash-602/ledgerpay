package com.ledgerpay.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end tests through HTTP: request JSON in, response JSON and status codes out. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LedgerApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void depositThenReadBalanceAndStatement() throws Exception {
        String alice = createAccount("Alice");

        mvc.perform(post("/api/wallet/deposits").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accountId": "%s", "amount": 150050, "bankReference": "%s"}
                                """.formatted(alice, "BANK-" + UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andExpect(jsonPath("$.transaction.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.transaction.entries.length()").value(2));

        mvc.perform(get("/api/accounts/{id}/balance", alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(150050))
                .andExpect(jsonPath("$.currency").value("INR"));

        mvc.perform(get("/api/accounts/{id}/entries", alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].amount").value(150050));
    }

    @Test
    void unbalancedManualTransactionReturns422() throws Exception {
        String alice = createAccount("Alice");
        String bob = createAccount("Bob");

        mvc.perform(post("/api/ledger/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"description": "broken", "entries": [
                          {"accountId": "%s", "amount": -100},
                          {"accountId": "%s", "amount": 99}
                        ]}""".formatted(alice, bob)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Business rule violated"));
    }

    @Test
    void transferWithoutFundsReturns422() throws Exception {
        String alice = createAccount("Alice");
        String bob = createAccount("Bob");

        mvc.perform(post("/api/wallet/transfers").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId": "%s", "toAccountId": "%s", "amount": 100}
                                """.formatted(alice, bob)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Insufficient funds")));
    }

    @Test
    void invalidAccountRequestReturns400() throws Exception {
        mvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\", \"currency\": \"rupees\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.currency").exists());
    }

    @Test
    void unsupportedCurrencyReturns422() throws Exception {
        mvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Zed\", \"currency\": \"JPY\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void unknownAccountBalanceReturns404() throws Exception {
        mvc.perform(get("/api/accounts/{id}/balance", "00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound());
    }

    @Test
    void ledgerTotalEndpointReportsBalanced() throws Exception {
        mvc.perform(get("/api/ledger/total"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.balanced").value(true));
    }

    private String createAccount(String name) throws Exception {
        String body = mvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\", \"currency\": \"INR\"}".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return node.get("id").asText();
    }
}
