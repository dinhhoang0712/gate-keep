package com.ticketing.payment.domain.exception;

/** A payment/admin request is syntactically well formed but semantically invalid (maps to HTTP 400). */
public class InvalidPaymentInputException extends RuntimeException {
    public InvalidPaymentInputException(String message) {
        super(message);
    }
}
