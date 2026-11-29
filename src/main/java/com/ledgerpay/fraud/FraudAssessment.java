package com.ledgerpay.fraud;

import java.util.List;

/**
 * @param score   0-100, higher means riskier
 * @param reasons one human-readable line per rule that fired
 */
public record FraudAssessment(FraudDecision decision, int score, List<String> reasons) {

    public boolean declined() {
        return decision == FraudDecision.DECLINE;
    }
}
