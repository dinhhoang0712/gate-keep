package com.ticketing.shared.infrastructure.audit.relay;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Relay backlog gauges for alerting (WP12-09): {@code audit_relay_backlog_events} = ledger rows not yet PUBLISHED and
 * {@code audit_relay_oldest_unpublished_age_seconds} = age of the oldest of them (0 when none; -1 when the database cannot be read).
 * One cheap indexed query (idx_audit_delivery_open) at most every 10 seconds, however often it is scraped.
 */
final class AuditRelayBacklogMetrics {
    private static final long DEFAULT_CACHE_MILLIS = 10_000;

    private final long cacheMillis;

    private long backlog;
    private double oldestAge = -1;
    private long sampledAt;

    private AuditRelayBacklogMetrics(long cacheMillis) {
        this.cacheMillis = cacheMillis;
    }

    static void register(JdbcTemplate jdbc, MeterRegistry meters) {
        register(jdbc, meters, DEFAULT_CACHE_MILLIS);
    }

    static void register(JdbcTemplate jdbc, MeterRegistry meters, long cacheMillis) {
        AuditRelayBacklogMetrics m = new AuditRelayBacklogMetrics(cacheMillis);
        // strongReference: the sampler is a local object; Micrometer would otherwise hold it weakly and the gauge turns NaN after a GC
        Gauge.builder("audit_relay_backlog_events", m, x -> x.sample(jdbc).backlog).strongReference(true).register(meters);
        Gauge.builder("audit_relay_oldest_unpublished_age_seconds", m, x -> x.sample(jdbc).oldestAge).strongReference(true).register(meters);
    }

    private synchronized AuditRelayBacklogMetrics sample(JdbcTemplate jdbc) {
        long now = System.currentTimeMillis();
        if (now - sampledAt < cacheMillis) {
            return this;
        }
        sampledAt = now;
        try {
            jdbc.query("""
                    SELECT count(*), coalesce(extract(epoch FROM (now() - min(s.occurred_at))), 0)
                    FROM audit_delivery_state d JOIN audit_source_event s ON s.event_id = d.event_id WHERE d.status <> 'PUBLISHED'""", rs -> {
                backlog = rs.getLong(1);
                oldestAge = rs.getDouble(2);
            });
        } catch (RuntimeException e) {
            backlog = -1;
            oldestAge = -1;
        }
        return this;
    }
}
