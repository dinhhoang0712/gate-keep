package com.ticketing.catalog.domain.model;

import java.util.ArrayList;
import java.util.List;

/**
 * The one place a reservation's price is computed - used both to quote and to actually reserve, so
 * what the buyer is shown is exactly what they are charged. Integer cents throughout (checked arithmetic:
 * an overflow is an error, never a silently wrong price).
 * <p>
 * PD-16 / BRule-016: the coupon discount applies per purchased unit; the reservation's whole net total is then
 * split across <em>all</em> its physical tickets (not per bundle): {@code base = floor(total / N)} and the first
 * {@code total mod N} tickets, in ordinal order, carry one extra cent, so the parts always add up exactly.
 * Example: unit 10001, bundle 2, 2 units -> total 20002 over 4 tickets = [5001, 5001, 5000, 5000].
 */
public final class PriceCalculator {

    /** Largest amount the platform handles end to end (JSON numbers in the Web client are exact up to 2^53-1). */
    public static final long MAX_SAFE_CENTS = 9_007_199_254_740_991L;

    private PriceCalculator() {
    }

    public record Result(long grossCents, long discountCents, long totalCents, List<Long> perTicketCents) {
        public int ticketCount() {
            return perTicketCents.size();
        }
    }

    /**
     * @param unitPriceCents price of one unit (one ticket, or one whole bundle)
     * @param bundleSize     tickets per unit (1 for ordinary tickets)
     * @param units          how many units are bought
     * @param coupon         optional, already validated by the caller
     * @throws ArithmeticException when any amount does not fit a long
     */
    public static Result price(long unitPriceCents, int bundleSize, int units, Coupon coupon) {
        if (unitPriceCents < 0 || bundleSize < 1 || units < 1) {
            throw new IllegalArgumentException("price, bundleSize and units must be non-negative / positive");
        }
        long discountPerUnit = coupon == null ? 0 : Math.min(coupon.discountFor(unitPriceCents), unitPriceCents);
        long netPerUnit = unitPriceCents - discountPerUnit;
        long gross = Math.multiplyExact(unitPriceCents, (long) units);
        if (gross > MAX_SAFE_CENTS) {
            throw new ArithmeticException("amount exceeds the supported range");
        }
        long discount = Math.multiplyExact(discountPerUnit, (long) units);
        long total = Math.multiplyExact(netPerUnit, (long) units);
        int tickets = Math.multiplyExact(bundleSize, units);

        long base = total / tickets;
        long remainder = total % tickets;
        List<Long> perTicket = new ArrayList<>(tickets);
        for (int i = 0; i < tickets; i++) {
            perTicket.add(base + (i < remainder ? 1 : 0));
        }
        return new Result(gross, discount, total, perTicket);
    }
}
