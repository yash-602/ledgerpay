package com.ledgerpay.payment;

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

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestData data;

    @Test
    void fullLifecycleOverHttp() throws Exception {
        Account customer = data.fundedAccount("Customer", 50_000);
        Account merchant = data.account("Merchant");

        String created = mvc.perform(post("/api/payments").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantAccountId": "%s", "amount": 20000, "description": "Headphones"}
                                """.formatted(merchant.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(created).get("id").asText();

        mvc.perform(post("/api/payments/{id}/authorize", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerAccountId\": \"%s\"}".formatted(customer.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"));

        mvc.perform(post("/api/payments/{id}/capture", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.feeAmount").value(400));

        mvc.perform(post("/api/payments/{id}/capture", id))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/payments/{id}/refunds", id).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 5000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.refundableAmount").value(15000));

        mvc.perform(get("/api/payments/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ledgerTransactions.length()").value(3))
                .andExpect(jsonPath("$.ledgerTransactions[0].type").value("PAYMENT_AUTHORIZATION"))
                .andExpect(jsonPath("$.ledgerTransactions[2].type").value("PAYMENT_REFUND"));
    }

    @Test
    void unknownPaymentReturns404() throws Exception {
        mvc.perform(get("/api/payments/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }
}
