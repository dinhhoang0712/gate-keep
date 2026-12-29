package com.ticketing.payment.domain.exception;

/** The authoritative total cannot be expressed in VNPay's protocol; nothing is saved or sent (maps to 409 like any unavailable method). */
public class VnpayAmountNotSupportedException extends PaymentMethodUnavailableException {
    public VnpayAmountNotSupportedException(String message) {
        super(message);
    }
}
