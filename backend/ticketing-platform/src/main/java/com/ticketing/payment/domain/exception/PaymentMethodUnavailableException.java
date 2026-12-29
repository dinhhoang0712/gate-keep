package com.ticketing.payment.domain.exception;

/** The requested payment method is not enabled by server configuration (never selected by the client). */
public class PaymentMethodUnavailableException extends RuntimeException {
    public PaymentMethodUnavailableException(String message) {
        super(message);
    }
}
