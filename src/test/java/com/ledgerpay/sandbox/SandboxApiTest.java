package com.ledgerpay.sandbox;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SandboxApiTest {

    @Autowired MockMvc mvc;

    @Test
    void createsAFundedPrivateSandboxThroughTheLedger() throws Exception {
        mvc.perform(post("/api/sandbox"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accounts.customer.account.balance").value(500_000))
                .andExpect(jsonPath("$.accounts.friend.account.balance").value(100_000))
                .andExpect(jsonPath("$.accounts.merchant.account.balance").value(0))
                .andExpect(jsonPath("$.accounts.merchant.webhookEndpointId").exists())
                .andExpect(jsonPath("$.accounts.customer.webhookEndpointId").doesNotExist())
                .andExpect(jsonPath("$.systemAccounts.PAYMENT_HOLDS").exists());

        mvc.perform(get("/api/ledger/total")).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void createsScenarioAccountWithFlakyWebhookEndpoint() throws Exception {
        mvc.perform(post("/api/sandbox/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Flaky store\",\"deposit\":0,\"webhookFailTimes\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.account.name").value("Flaky store"))
                .andExpect(jsonPath("$.webhookEndpointId").exists());

        mvc.perform(get("/api/webhooks/endpoints"))
                .andExpect(jsonPath("$[0].url").value(containsString("failTimes=2")));
    }

    @Test
    void rejectsOversizedDeposit() throws Exception {
        mvc.perform(post("/api/sandbox/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Whale\",\"deposit\":10000001}"))
                .andExpect(status().isBadRequest());
    }
}
