package com.ticketing.payment.domain.exception;

/** New payment creation requires a verified email (BRule-004 / PD-08); recovery of an existing payment does not. */
public class PaymentEmailNotVerifiedException extends RuntimeException {
    public PaymentEmailNotVerifiedException() {
        super("Email must be verified before a new payment can be started");
    }
}
