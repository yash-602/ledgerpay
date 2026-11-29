package com.ledgerpay.payment;

import com.ledgerpay.common.ConflictException;

import java.util.UUID;

public class InvalidStateTransitionException extends ConflictException {

    public InvalidStateTransitionException(UUID paymentId, PaymentStatus from, PaymentStatus to) {
        super("Payment " + paymentId + " cannot move from " + from + " to " + to);
    }
}
