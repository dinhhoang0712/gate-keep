package com.ticketing.notification.infrastructure.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Backlog gauges read straight from notification_deliveries (the source of truth), evaluated on scrape. */
@Component
public class NotificationBacklogMetrics {

    public NotificationBacklogMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        for (String status : new String[]{"PENDING", "SENT", "FAILED", "UNKNOWN", "SKIPPED"}) {
            Gauge.builder("notification.deliveries", () -> count(jdbc, status)).tag("status", status).register(registry);
        }
        Gauge.builder("notification.pending.oldest_age_seconds", () -> {
            try {
                Double v = jdbc.queryForObject("SELECT COALESCE(EXTRACT(EPOCH FROM (now() - min(created_at))), 0) FROM notification_deliveries WHERE status = 'PENDING'", Double.class);
                return v == null ? 0 : v;
            } catch (RuntimeException e) {
                return Double.NaN;
            }
        }).register(registry);
    }

    private static double count(JdbcTemplate jdbc, String status) {
        try {
            Long n = jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE status = ?", Long.class, status);
            return n == null ? 0 : n;
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
