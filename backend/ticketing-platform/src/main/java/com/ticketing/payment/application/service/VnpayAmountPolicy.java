package com.ticketing.payment.application.service;

import com.ticketing.payment.domain.exception.VnpayAmountNotSupportedException;

/**
 * VNPay-only monetary eligibility (D-14 / XB-11 / F-14). Internal amounts stay integer 1/100 VND (PD-16) and are sent unchanged as
 * {@code vnp_Amount}, which VNPay defines as VND x 100. Only protocol rules verified against the VNPay documentation are enforced:
 * <ul>
 *   <li>{@code vnp_Amount} has at most 12 digits (documented format), so the ceiling is 999,999,999,999;</li>
 *   <li>{@code vnp_Amount} carries whole VND only (no decimals): the stored amount must be a multiple of 100, because rounding a
 *       charge silently would let the buyer pay a different amount than the order total.</li>
 * </ul>
 * Per-transaction minimums/maximums of a particular merchant account are NOT verified and are deliberately not enforced here; MOCK, FREE
 * and historical amounts are never restricted by this class.
 */
public final class VnpayAmountPolicy {
    public static final long MAX_VNP_AMOUNT = 999_999_999_999L;
    private static final long CENTS_PER_VND = 100L;

    private VnpayAmountPolicy() {
    }

    public static void requireSupported(long amountCents) {
        if (amountCents <= 0) {
            throw new VnpayAmountNotSupportedException("VNPay cannot collect a zero or negative amount");
        }
        if (amountCents > MAX_VNP_AMOUNT) {
            throw new VnpayAmountNotSupportedException("The order total exceeds what VNPay can collect in one transaction");
        }
        if (amountCents % CENTS_PER_VND != 0) {
            throw new VnpayAmountNotSupportedException("VNPay can only collect a whole number of VND");
        }
    }
}
