package com.ticketing.payment.application.service;

import java.time.Duration;
import java.time.Instant;

/**
 * Durable reconciliation cadence (D-07): first query 60 s after creation, fast during the first 30 minutes, about hourly until
 * 24 hours, then a bounded follow-up queue. Pure and clock-free so the schedule is deterministic in tests.
 */
public final class ReconciliationSchedule {

    public static final Duration FIRST_QUERY_DELAY = Duration.ofSeconds(60);
    public static final Duration ALERT_AFTER = Duration.ofMinutes(5);
    public static final Duration CLAIM_TTL = Duration.ofMinutes(2);
    static final Duration FAST_PHASE = Duration.ofMinutes(30);
    static final Duration HOURLY_PHASE = Duration.ofHours(24);

    private ReconciliationSchedule() {
    }

    /** Delay before the next query for an item whose reference instant (creation, or the moment it was closed) is {@code age} old. */
    public static Duration delayFor(Duration age, Duration followUp) {
        if (age.compareTo(Duration.ofMinutes(5)) < 0) {
            return Duration.ofSeconds(60);
        }
        if (age.compareTo(FAST_PHASE) < 0) {
            return Duration.ofMinutes(2);
        }
        if (age.compareTo(HOURLY_PHASE) < 0) {
            return Duration.ofMinutes(60);
        }
        return followUp;
    }

    public static Instant nextQueryAt(Instant now, Instant reference, Duration followUp) {
        Duration age = Duration.between(reference, now);
        return now.plus(delayFor(age.isNegative() ? Duration.ZERO : age, followUp));
    }
}
