package com.ledgerpay.fraud;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit tests: no Spring, no database, runs in milliseconds. */
class FraudRulesTest {

    private final FraudRules rules = new FraudRules(new FraudProperties(
            5_000_000, 5, Duration.ofSeconds(60), 5, 500_000, 3), "INR");

    @Test
    void ordinaryPaymentIsApproved() {
        FraudAssessment a = rules.evaluate(10_000, 0, List.of(8_000L, 12_000L, 9_000L));
        assertThat(a.decision()).isEqualTo(FraudDecision.APPROVE);
        assertThat(a.score()).isZero();
        assertThat(a.reasons()).isEmpty();
    }

    @Test
    void amountAboveLimitIsDeclined() {
        FraudAssessment a = rules.evaluate(5_000_001, 0, List.of());
        assertThat(a.decision()).isEqualTo(FraudDecision.DECLINE);
        assertThat(a.reasons()).singleElement().asString().startsWith("AMOUNT_LIMIT");
    }

    @Test
    void amountExactlyAtLimitIsAllowed() {
        assertThat(rules.evaluate(5_000_000, 0, List.of()).decision()).isEqualTo(FraudDecision.APPROVE);
    }

    @Test
    void tooManyAttemptsInWindowIsDeclined() {
        assertThat(rules.evaluate(100, 4, List.of()).decision()).isEqualTo(FraudDecision.APPROVE);
        FraudAssessment a = rules.evaluate(100, 5, List.of());
        assertThat(a.decision()).isEqualTo(FraudDecision.DECLINE);
        assertThat(a.reasons()).singleElement().asString().startsWith("VELOCITY");
    }

    @Test
    void unusuallyLargeAmountIsFlaggedForReview() {
        FraudAssessment a = rules.evaluate(1_000_000, 0, List.of(10_000L, 20_000L, 15_000L));
        assertThat(a.decision()).isEqualTo(FraudDecision.REVIEW);
        assertThat(a.reasons()).singleElement().asString().startsWith("ANOMALY");
    }

    @Test
    void anomalyNeedsEnoughHistory() {
        assertThat(rules.evaluate(1_000_000, 0, List.of(10_000L, 20_000L)).decision())
                .isEqualTo(FraudDecision.APPROVE);
    }

    @Test
    void smallAmountsAreNeverAnomalies() {
        assertThat(rules.evaluate(400_000, 0, List.of(100L, 100L, 100L)).decision())
                .isEqualTo(FraudDecision.APPROVE);
    }

    @Test
    void scoresAddUpButAreCappedAt100() {
        FraudAssessment a = rules.evaluate(9_000_000, 10, List.of(1_000L, 1_000L, 1_000L));
        assertThat(a.decision()).isEqualTo(FraudDecision.DECLINE);
        assertThat(a.reasons()).hasSize(3);
        assertThat(a.score()).isEqualTo(100);
    }
}
