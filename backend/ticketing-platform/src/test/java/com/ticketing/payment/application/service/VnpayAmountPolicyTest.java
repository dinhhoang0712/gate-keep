package com.ticketing.payment.application.service;

import com.ticketing.payment.domain.exception.VnpayAmountNotSupportedException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** F-14 / XB-11 boundaries: only verified protocol limits, integer 1/100 VND, no rounding. */
class VnpayAmountPolicyTest {

    @Test
    void acceptsWholeVndUpToTheTwelveDigitCeiling() {
        for (long ok : new long[]{100L, 500_000L, 5_000_000L, 999_999_999_900L}) {
            assertThatCode(() -> VnpayAmountPolicy.requireSupported(ok)).as("%d", ok).doesNotThrowAnyException();
        }
    }

    @Test
    void refusesAnythingAboveTwelveDigits() {
        assertThatThrownBy(() -> VnpayAmountPolicy.requireSupported(1_000_000_000_000L)).isInstanceOf(VnpayAmountNotSupportedException.class);
        assertThatThrownBy(() -> VnpayAmountPolicy.requireSupported(Long.MAX_VALUE)).isInstanceOf(VnpayAmountNotSupportedException.class);
    }

    @Test
    void refusesFractionalVndInsteadOfRounding() {
        for (long fractional : new long[]{1L, 99L, 101L, 5_000_050L, 999_999_999_999L}) {
            assertThatThrownBy(() -> VnpayAmountPolicy.requireSupported(fractional)).as("%d", fractional)
                    .isInstanceOf(VnpayAmountNotSupportedException.class);
        }
    }

    @Test
    void refusesZeroAndNegative() {
        assertThatThrownBy(() -> VnpayAmountPolicy.requireSupported(0)).isInstanceOf(VnpayAmountNotSupportedException.class);
        assertThatThrownBy(() -> VnpayAmountPolicy.requireSupported(-100)).isInstanceOf(VnpayAmountNotSupportedException.class);
    }
}
