package com.ticketing.payment.domain.exception;

/** The caller is not authorized to initiate the requested payment method (for example MOCK outside an approved test account). */
public class PaymentMethodForbiddenException extends RuntimeException {
    public PaymentMethodForbiddenException(String message) {
        super(message);
    }
}
