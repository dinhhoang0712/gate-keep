package com.ticketing.catalog.domain.model;

import com.ticketing.catalog.domain.exception.InvalidCouponException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PriceCalculatorTest {

    private static Coupon coupon(CouponType type, long value) {
        return Coupon.builder().couponId(UUID.randomUUID()).eventId(UUID.randomUUID()).code("X").discountType(type)
                .discountValue(value).active(true).build();
    }

    @Test
    void withoutACouponItIsPriceTimesQuantity() {
        var r = PriceCalculator.price(2_500_000, 1, 3, null);
        assertThat(r.grossCents()).isEqualTo(7_500_000);
        assertThat(r.discountCents()).isZero();
        assertThat(r.totalCents()).isEqualTo(7_500_000);
        assertThat(r.perTicketCents()).containsExactly(2_500_000L, 2_500_000L, 2_500_000L);
    }

    @Test
    void percentDiscountRoundsDownPerUnitLeavingNoCentsUnaccounted() {
        var r = PriceCalculator.price(999, 1, 2, coupon(CouponType.PERCENT, 10)); // 99.9 -> 99 off each
        assertThat(r.discountCents()).isEqualTo(198);
        assertThat(r.totalCents()).isEqualTo(2 * (999 - 99));
        assertThat(r.grossCents() - r.discountCents()).isEqualTo(r.totalCents());
    }

    @Test
    void fixedDiscountIsPerUnitAndNeverTakesMoreThanThePrice() {
        var r = PriceCalculator.price(500, 1, 2, coupon(CouponType.FIXED, 800));
        assertThat(r.totalCents()).isZero();
        assertThat(r.perTicketCents()).containsExactly(0L, 0L);
    }

    @Test
    void aReservationsTotalIsSplitAcrossAllItsTicketsToTheExactCent() {
        var r = PriceCalculator.price(1_000, 3, 2, null); // total 2000 over 6 tickets: base 333, first 2 carry +1 (PD-16)
        assertThat(r.ticketCount()).isEqualTo(6);
        assertThat(r.perTicketCents()).containsExactly(334L, 334L, 333L, 333L, 333L, 333L);
        assertThat(r.perTicketCents().stream().mapToLong(Long::longValue).sum()).isEqualTo(r.totalCents()).isEqualTo(2_000);
    }

    @Test
    void tcMon06CanonicalPd16Allocation() {
        var r = PriceCalculator.price(10_001, 2, 2, null);
        assertThat(r.totalCents()).isEqualTo(20_002);
        assertThat(r.perTicketCents()).containsExactly(5_001L, 5_001L, 5_000L, 5_000L);
        assertThat(r.perTicketCents()).isNotEqualTo(java.util.List.of(5_001L, 5_000L, 5_001L, 5_000L));
    }

    @Test
    void percentDiscountNeverOverflowsAndIsFlooredPerUnit() {
        long huge = Long.MAX_VALUE / 3;
        assertThat(coupon(CouponType.PERCENT, 100).discountFor(huge)).isEqualTo(huge);
        assertThat(coupon(CouponType.PERCENT, 33).discountFor(1_999)).isEqualTo(659); // floor(659.67)
    }

    @Test
    void overflowIsAnErrorNotAWrongPrice() {
        assertThatThrownBy(() -> PriceCalculator.price(Long.MAX_VALUE / 2 + 1, 1, 2, null)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void freeReservationAllocatesZeroToEveryTicket() {
        var r = PriceCalculator.price(0, 4, 2, null);
        assertThat(r.perTicketCents()).containsOnly(0L).hasSize(8);
        assertThat(r.totalCents()).isZero();
    }

    @Test
    void aCouponAppliesToTheWholeBundleUnit() {
        var r = PriceCalculator.price(1_000, 4, 1, coupon(CouponType.PERCENT, 50));
        assertThat(r.totalCents()).isEqualTo(500);
        assertThat(r.perTicketCents()).containsExactly(125L, 125L, 125L, 125L);
    }

    /** TC-CPN-01 (BATCH-09 DEF-CPN-01): the window is [validFrom, validUntil) - the end instant is already expired, the start instant is valid. */
    @Test
    void couponWindowIsHalfOpenAtBothBoundaries() {
        UUID eventId = UUID.randomUUID();
        TicketType type = TicketType.builder().ticketTypeId(UUID.randomUUID()).eventId(eventId).build();
        Instant from = Instant.parse("2026-12-20T00:00:00Z");
        Instant until = Instant.parse("2026-12-21T00:00:00Z");
        Coupon c = Coupon.builder().eventId(eventId).active(true).validFrom(from).validUntil(until).build();
        c.assertUsableFor(type, from);                       // inclusive start
        c.assertUsableFor(type, until.minusMillis(1));       // last valid instant
        assertThatThrownBy(() -> c.assertUsableFor(type, until)).isInstanceOf(InvalidCouponException.class).hasMessageContaining("expired");
        assertThatThrownBy(() -> c.assertUsableFor(type, from.minusMillis(1))).isInstanceOf(InvalidCouponException.class).hasMessageContaining("yet");
    }

    @Test
    void couponValidityRules() {
        UUID eventId = UUID.randomUUID();
        TicketType type = TicketType.builder().ticketTypeId(UUID.randomUUID()).eventId(eventId).build();
        Instant now = Instant.now();
        Coupon.builder().eventId(eventId).code("OK").discountType(CouponType.PERCENT).discountValue(10).active(true).build()
                .assertUsableFor(type, now); // no exception

        assertThatThrownBy(() -> Coupon.builder().eventId(eventId).discountType(CouponType.PERCENT).active(false).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class).hasMessageContaining("active");
        assertThatThrownBy(() -> Coupon.builder().eventId(UUID.randomUUID()).discountType(CouponType.PERCENT).active(true).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class).hasMessageContaining("apply");
        assertThatThrownBy(() -> Coupon.builder().eventId(eventId).ticketTypeId(UUID.randomUUID()).active(true).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class);
        assertThatThrownBy(() -> Coupon.builder().eventId(eventId).active(true).validUntil(now.minusSeconds(1)).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class).hasMessageContaining("expired");
        assertThatThrownBy(() -> Coupon.builder().eventId(eventId).active(true).validFrom(now.plusSeconds(60)).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class).hasMessageContaining("yet");
        assertThatThrownBy(() -> Coupon.builder().eventId(eventId).active(true).maxRedemptions(5).redeemedCount(5).build().assertUsableFor(type, now))
                .isInstanceOf(InvalidCouponException.class).hasMessageContaining("redeemed");
    }
}
