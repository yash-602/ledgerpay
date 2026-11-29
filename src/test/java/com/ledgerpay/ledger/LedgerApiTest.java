package com.ledgerpay.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end tests through HTTP: request JSON in, response JSON and status codes out. */
@SpringBootTest
@AutoConfigureMockMvc
class LedgerApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    void createAccountTopUpAndReadBalance() throws Exception {
        String alice = createAccount("Alice");
        String bank = findAccountIdByName("EXTERNAL_BANK");

        mvc.perform(post("/ledger/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"description": "top up", "entries": [
                          {"accountId": "%s", "amount": -150050},
                          {"accountId": "%s", "amount": 150050}
                        ]}""".formatted(bank, alice)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.entries.length()").value(2));

        mvc.perform(get("/accounts/{id}/balance", alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceMinor").value(150050))
                .andExpect(jsonPath("$.currency").value("INR"));
    }

    @Test
    void unbalancedTransactionReturns422() throws Exception {
        String alice = createAccount("Alice");
        String bob = createAccount("Bob");

        mvc.perform(post("/ledger/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"description": "broken", "entries": [
                          {"accountId": "%s", "amount": -100},
                          {"accountId": "%s", "amount": 99}
                        ]}""".formatted(alice, bob)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Invalid transaction"));
    }

    @Test
    void invalidAccountRequestReturns400() throws Exception {
        mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\", \"currency\": \"rupees\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.currency").exists());
    }

    @Test
    void unknownAccountBalanceReturns404() throws Exception {
        mvc.perform(get("/accounts/{id}/balance", "00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound());
    }

    private String createAccount(String name) throws Exception {
        String body = mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\", \"currency\": \"INR\"}".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    private String findAccountIdByName(String name) throws Exception {
        String body = mvc.perform(get("/accounts")).andReturn().getResponse().getContentAsString();
        for (JsonNode account : json.readTree(body)) {
            if (account.get("name").asText().equals(name)) {
                return account.get("id").asText();
            }
        }
        throw new AssertionError("No account named " + name);
    }
}
