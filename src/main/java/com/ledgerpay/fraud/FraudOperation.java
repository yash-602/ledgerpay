package com.ledgerpay.fraud;

/** Operations that move money out of a customer's account and are therefore risk-checked. */
public enum FraudOperation {
    TRANSFER,
    WITHDRAWAL,
    PAYMENT
}
