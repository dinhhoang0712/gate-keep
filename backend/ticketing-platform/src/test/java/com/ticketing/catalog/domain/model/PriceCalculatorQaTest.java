package com.ticketing.catalog.domain.model;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BATCH-04 QA matrix, pricing group PRC (unit level). Method names start with the QA test-case id. */
class PriceCalculatorQaTest {

    private static Coupon percent(long p) { return Coupon.builder().discountType(CouponType.PERCENT).discountValue(p).active(true).build(); }
    private static Coupon fixed(long v) { return Coupon.builder().discountType(CouponType.FIXED).discountValue(v).active(true).build(); }

    @Test
    void PRC_02_aSingleBundleOfThreeSplitsTheRemainderOverTheFirstTickets() {
        assertThat(PriceCalculator.price(10_001, 3, 1, null).perTicketCents()).containsExactly(3_334L, 3_334L, 3_333L);
    }

    @Test
    void PRC_04_anOrdinaryTicketHasNoRemainderToSpread() {
        var r = PriceCalculator.price(12_345, 1, 3, null);
        assertThat(r.perTicketCents()).containsExactly(12_345L, 12_345L, 12_345L);
        assertThat(r.totalCents()).isEqualTo(37_035);
    }

    @Test
    void PRC_07_aFixedDiscountLargerThanThePriceLeavesNetZeroNeverNegative() {
        var r = PriceCalculator.price(1_000, 2, 2, fixed(5_000));
        assertThat(r.totalCents()).isZero();
        assertThat(r.discountCents()).isEqualTo(2_000);
        assertThat(r.perTicketCents()).containsOnly(0L);
    }

    @Test
    void PRC_08_aHundredPercentCouponProducesAFreeReservation() {
        var r = PriceCalculator.price(10_001, 2, 2, percent(100));
        assertThat(r.totalCents()).isZero();
        assertThat(r.discountCents()).isEqualTo(r.grossCents());
    }

    @Test
    void PRC_11_aNegativeStoredPriceIsRefusedNotPriced() {
        assertThatThrownBy(() -> PriceCalculator.price(-1, 1, 1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void PRC_12_tenThousandRandomInputsAlwaysSumExactlyAndDifferByAtMostOneCent() {
        Random rnd = new Random(20261211);
        for (int i = 0; i < 10_000; i++) {
            long price = rnd.nextInt(500_000_000);
            int bundle = 1 + rnd.nextInt(20), units = 1 + rnd.nextInt(10);
            Coupon c = switch (rnd.nextInt(3)) { case 0 -> null; case 1 -> percent(1 + rnd.nextInt(100)); default -> fixed(1 + rnd.nextInt(400_000_000)); };
            var r = PriceCalculator.price(price, bundle, units, c);
            assertThat(r.perTicketCents()).hasSize(bundle * units);
            assertThat(r.perTicketCents().stream().mapToLong(Long::longValue).sum()).isEqualTo(r.totalCents());
            assertThat(r.totalCents()).isEqualTo(r.grossCents() - r.discountCents()).isGreaterThanOrEqualTo(0);
            long min = r.perTicketCents().stream().mapToLong(Long::longValue).min().orElseThrow();
            long max = r.perTicketCents().stream().mapToLong(Long::longValue).max().orElseThrow();
            assertThat(max - min).isLessThanOrEqualTo(1);
        }
    }

    @Test
    void PRC_13_theExtraCentsAlwaysGoToTheLowestOrdinalsAndTheResultIsDeterministic() {
        List<Long> first = PriceCalculator.price(10_001, 2, 2, null).perTicketCents();
        assertThat(first).containsExactly(5_001L, 5_001L, 5_000L, 5_000L);
        for (int i = 0; i < 100; i++) assertThat(PriceCalculator.price(10_001, 2, 2, null).perTicketCents()).isEqualTo(first);
    }

    @Test
    void PRC_16_anAmountAboveTheSupportedRangeIsAnErrorNotAWrongPrice() {
        assertThatThrownBy(() -> PriceCalculator.price(PriceCalculator.MAX_SAFE_CENTS / 2 + 1, 1, 2, null)).isInstanceOf(ArithmeticException.class);
        assertThat(PriceCalculator.price(PriceCalculator.MAX_SAFE_CENTS / 10, 1, 10, null).grossCents()).isLessThanOrEqualTo(PriceCalculator.MAX_SAFE_CENTS);
    }
}
