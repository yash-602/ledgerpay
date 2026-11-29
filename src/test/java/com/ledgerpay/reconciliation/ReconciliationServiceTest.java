package com.ledgerpay.reconciliation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.TestData;
import com.ledgerpay.account.Account;
import com.ledgerpay.payment.Payment;
import com.ledgerpay.payment.PaymentService;
import com.ledgerpay.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ReconciliationServiceTest {

    @Autowired ReconciliationService reconciliation;
    @Autowired WalletService wallet;
    @Autowired PaymentService payments;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired TestData data;

    @Test
    void healthyLedgerPassesEveryCheck() {
        Account a = data.fundedAccount("A", 50_000);
        Account m = data.account("M");
        Payment p = payments.create(m.getId(), 1_000, "x");
        payments.authorize(p.getId(), a.getId());

        ReconciliationRun run = reconciliation.runLedgerChecks();

        assertThat(run.getStatus()).as(run.getDetails()).isEqualTo(ReconciliationRun.Status.PASSED);
    }

    @Test
    void detectsCachedBalanceDriftCausedOutsideTheLedger() throws Exception {
        Account victim = data.fundedAccount("Tampered", 10_000);
        // Simulate a bug or a manual SQL edit that changes a balance without a ledger entry.
        jdbc.update("update accounts set balance = balance + 1 where id = ?", victim.getId());
        try {
            ReconciliationRun run = reconciliation.runLedgerChecks();

            assertThat(run.getStatus()).isEqualTo(ReconciliationRun.Status.FAILED);
            JsonNode checks = json.readTree(run.getDetails()).get("checks");
            boolean driftCaught = false;
            for (JsonNode c : checks) {
                if (c.get("name").asText().equals("cached_balances_match_entries")) {
                    driftCaught = !c.get("passed").asBoolean() && c.get("detail").asText().contains(victim.getId().toString());
                }
            }
            assertThat(driftCaught).isTrue();
        } finally {
            jdbc.update("update accounts set balance = balance - 1 where id = ?", victim.getId());
        }
    }

    @Test
    void bankStatementMatchingFindsEveryKindOfDiscrepancy() throws Exception {
        Account a = data.account("Bank recon");
        String ref1 = "REF-" + UUID.randomUUID();
        String ref2 = "REF-" + UUID.randomUUID();
        wallet.deposit(a.getId(), 10_000, ref1);
        wallet.deposit(a.getId(), 20_000, ref2);

        // Start from a statement that matches the whole ledger, then break it on purpose.
        String statement = reconciliation.sampleStatement(false)
                .replace(ref1 + ",DEPOSIT,10000", ref1 + ",DEPOSIT,10500")   // amount mismatch
                .replace(ref2 + ",DEPOSIT,20000\n", "")                       // missing at the bank
                + "UNKNOWN-REF,DEPOSIT,999\n";                                // missing in our ledger

        ReconciliationRun run = reconciliation.reconcileBankStatement(statement);
        JsonNode report = json.readTree(run.getDetails());

        assertThat(run.getStatus()).isEqualTo(ReconciliationRun.Status.FAILED);
        assertThat(report.get("amountMismatches").get(0).get("reference").asText()).isEqualTo(ref1);
        assertThat(report.get("missingInBank").toString()).contains(ref2);
        assertThat(report.get("missingInLedger").get(0).get("reference").asText()).isEqualTo("UNKNOWN-REF");
    }

    @Test
    void matchingStatementPasses() {
        Account a = data.account("Clean recon");
        wallet.deposit(a.getId(), 7_700, "REF-" + UUID.randomUUID());

        ReconciliationRun run = reconciliation.reconcileBankStatement(reconciliation.sampleStatement(false));

        assertThat(run.getStatus()).as(run.getSummary()).isEqualTo(ReconciliationRun.Status.PASSED);
    }
}
