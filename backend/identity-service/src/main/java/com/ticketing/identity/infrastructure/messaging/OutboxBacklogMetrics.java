package com.ticketing.identity.infrastructure.messaging;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Business outbox backlog, read from {@code outbox_events} on scrape. A growing age means the relay or Kafka is stuck. */
@Component
public class OutboxBacklogMetrics {

    public OutboxBacklogMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        Gauge.builder("outbox.pending", () -> value(jdbc,
                "SELECT count(*) FROM outbox_events WHERE published_at IS NULL")).register(registry);
        Gauge.builder("outbox.pending.oldest_age_seconds", () -> value(jdbc,
                "SELECT COALESCE(EXTRACT(EPOCH FROM (now() - min(created_at))), 0) FROM outbox_events WHERE published_at IS NULL")).register(registry);
    }

    private static double value(JdbcTemplate jdbc, String sql) {
        try {
            Number n = jdbc.queryForObject(sql, Number.class);
            return n == null ? 0 : n.doubleValue();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
