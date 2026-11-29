package com.ledgerpay.fraud;

public enum FraudDecision {
    /** No rule fired. */
    APPROVE,
    /** Allowed, but flagged for a human to look at. */
    REVIEW,
    /** Blocked. No money moves. */
    DECLINE
}
