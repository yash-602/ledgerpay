package com.ledgerpay.webhook;

public enum DeliveryStatus {
    /** Waiting for its next attempt. */
    PENDING,
    /** The endpoint answered 2xx. */
    DELIVERED,
    /** Gave up after the maximum number of attempts (dead letter). Can be retried manually. */
    FAILED
}
