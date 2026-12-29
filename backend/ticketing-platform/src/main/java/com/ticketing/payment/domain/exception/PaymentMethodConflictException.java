package com.ticketing.payment.domain.exception;

/** A repeated request names a different method than the payment already created for the reservation; the payment is never changed. */
public class PaymentMethodConflictException extends RuntimeException {
    public PaymentMethodConflictException(String message) {
        super(message);
    }
}
