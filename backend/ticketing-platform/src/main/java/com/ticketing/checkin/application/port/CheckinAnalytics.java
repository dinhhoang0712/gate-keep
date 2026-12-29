package com.ticketing.checkin.application.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * BATCH-11 Check-in Operations read model (docs/design/batch-11/02-Metric-Dictionary.md, section CHK). Everything is derived from
 * {@code checkin_records}, i.e. only what the server has authoritatively decided. Offline observations that were never synced are unknown to
 * the server: {@code deviceBacklogObservable} is always false and no figure here estimates them.
 */
public record CheckinAnalytics(
        UUID eventId, Instant asOf,
        long scanAttempts, Map<String, Long> attemptsByOutcome,
        long acceptedEntries, long uniqueAcceptedTickets, long acceptedOnline, long acceptedOffline,
        long duplicateAttempts, long rejectedAttempts,
        long eligibleTickets, long attendedEligibleTickets, BigDecimal attendanceRate,
        List<DeviceLine> devices, OfflineSync offlineSync, boolean deviceBacklogObservable) {

    public record DeviceLine(UUID deviceId, String label, String status, Instant lastSeenAt, long scanAttempts, long accepted,
                             long acceptedOffline, long duplicate, long rejected) {
    }

    /** Only observations that have reached the server. latency = server_received_at - client_checkin_at, clamped at 0 (negative = clock skew). */
    public record OfflineSync(long observationsSynced, long admissionsProvisionallyAdmitted, long confirmedAccepted, long conflicts,
                              long afterAuthority, long recoveredForReview, long negativeLatencyCount,
                              Double latencyAvgSeconds, Double latencyP50Seconds, Double latencyP95Seconds, Double latencyMaxSeconds) {
    }
}
