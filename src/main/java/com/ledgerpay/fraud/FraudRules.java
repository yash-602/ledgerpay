package com.ledgerpay.fraud;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure rule engine: no database, no Spring. Given the facts about a request it
 * returns a decision, which makes every rule easy to unit test.
 *
 * Rules:
 *   AMOUNT_LIMIT  single amount above the hard limit          -> DECLINE
 *   VELOCITY      too many attempts from one account recently  -> DECLINE
 *   ANOMALY       amount far above the account's usual amount  -> REVIEW
 */
public class FraudRules {

    static final int AMOUNT_LIMIT_SCORE = 70;
    static final int VELOCITY_SCORE = 60;
    static final int ANOMALY_SCORE = 40;

    private final FraudProperties props;

    public FraudRules(FraudProperties props) {
        this.props = props;
    }

    /**
     * @param amount         requested amount in minor units
     * @param recentAttempts risk-checked attempts by this account inside the velocity window
     * @param recentAmounts  the account's most recent debit amounts (positive numbers)
     */
    public FraudAssessment evaluate(long amount, long recentAttempts, List<Long> recentAmounts) {
        List<String> reasons = new ArrayList<>();
        int score = 0;
        boolean decline = false;
        boolean review = false;

        if (amount > props.maxAmount()) {
            reasons.add("AMOUNT_LIMIT: amount " + amount + " exceeds the single-transaction limit of " + props.maxAmount());
            score += AMOUNT_LIMIT_SCORE;
            decline = true;
        }

        if (recentAttempts >= props.velocityMaxCount()) {
            reasons.add("VELOCITY: " + recentAttempts + " attempts in the last "
                    + props.velocityWindow().toSeconds() + "s (max " + props.velocityMaxCount() + ")");
            score += VELOCITY_SCORE;
            decline = true;
        }

        if (recentAmounts.size() >= props.anomalyMinHistory() && amount >= props.anomalyMinAmount()) {
            double average = recentAmounts.stream().mapToLong(Long::longValue).average().orElse(0);
            if (average > 0 && amount > average * props.anomalyMultiplier()) {
                reasons.add(String.format("ANOMALY: amount is %.1fx this account's recent average of %.0f",
                        amount / average, average));
                score += ANOMALY_SCORE;
                review = true;
            }
        }

        FraudDecision decision = decline ? FraudDecision.DECLINE
                : review ? FraudDecision.REVIEW
                : FraudDecision.APPROVE;
        return new FraudAssessment(decision, Math.min(score, 100), List.copyOf(reasons));
    }
}
