package com.ticketing.audit.query;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Operational gauges for alerting (WP12-09), all derived from the audit database with one cheap read at most every 15 seconds however often they
 * are scraped. A value of -1 means "unknown" (nothing recorded yet, or the database could not be read) and must alert separately from 0.
 * <ul>
 *   <li>{@code audit_reconciliation_open_items{source_service,kind}}: open discrepancies by kind (CONFLICT and ORPHAN_IN_CENTRAL never auto-close)</li>
 *   <li>{@code audit_reconciliation_last_complete_age_seconds{source_service}}: age of the last COMPLETED reconciliation</li>
 *   <li>{@code audit_reconciliation_last_run_failed{source_service}}: 1 when the most recent finished run was not COMPLETED</li>
 *   <li>{@code audit_ingestion_unresolved_failures}: quarantined events not yet resolved (the DLT backlog that needs a human)</li>
 * </ul>
 */
@Component
class OperationalMetrics {
    private static final long CACHE_MILLIS = 15_000;
    static final List<String> SOURCES = List.of("identity-service", "ticketing-platform");
    static final List<String> KINDS = List.of("NOT_YET_PUBLISHED", "PUBLISHED_NOT_INGESTED", "IN_DLT", "MISSING_IN_CENTRAL", "CONFLICT", "SOURCE_UNAVAILABLE", "ORPHAN_IN_CENTRAL");

    private final JdbcTemplate jdbc;
    private final Map<String, Double> values = new ConcurrentHashMap<>();
    private volatile long sampledAt;

    OperationalMetrics(JdbcTemplate jdbc, MeterRegistry meters) {
        this.jdbc = jdbc;
        for (String source : SOURCES) {
            for (String kind : KINDS) {
                String key = "open|" + source + "|" + kind;
                meters.gauge("audit_reconciliation_open_items", io.micrometer.core.instrument.Tags.of("source_service", source, "kind", kind), this, m -> m.value(key));
            }
            meters.gauge("audit_reconciliation_last_complete_age_seconds", io.micrometer.core.instrument.Tags.of("source_service", source), this, m -> m.value("age|" + source));
            meters.gauge("audit_reconciliation_last_run_failed", io.micrometer.core.instrument.Tags.of("source_service", source), this, m -> m.value("failed|" + source));
        }
        meters.gauge("audit_ingestion_unresolved_failures", this, m -> m.value("failures"));
    }

    private double value(String key) {
        refreshIfStale();
        return values.getOrDefault(key, -1.0);
    }

    private synchronized void refreshIfStale() {
        long now = System.currentTimeMillis();
        if (now - sampledAt < CACHE_MILLIS) {
            return;
        }
        sampledAt = now;
        try {
            for (String source : SOURCES) {
                for (String kind : KINDS) {
                    values.put("open|" + source + "|" + kind, 0.0);
                }
            }
            jdbc.query("SELECT source_service, kind, count(*) FROM audit_reconciliation_items WHERE closed_at IS NULL GROUP BY 1, 2",
                    rs -> { values.put("open|" + rs.getString(1) + "|" + rs.getString(2), rs.getDouble(3)); });
            for (String source : SOURCES) {
                values.put("age|" + source, -1.0);
                values.put("failed|" + source, 0.0);
            }
            jdbc.query("SELECT source_service, extract(epoch FROM (now() - last_complete_started_at)) FROM audit_source_checkpoints",
                    rs -> { values.put("age|" + rs.getString(1), rs.getDouble(2)); });
            jdbc.query("""
                    SELECT DISTINCT ON (source_service) source_service, status FROM audit_reconciliation_runs
                    WHERE status <> 'RUNNING' ORDER BY source_service, started_at DESC""",
                    rs -> { values.put("failed|" + rs.getString(1), "COMPLETED".equals(rs.getString(2)) ? 0.0 : 1.0); });
            values.put("failures", jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE resolved_at IS NULL", Double.class));
        } catch (RuntimeException e) {
            values.replaceAll((k, v) -> -1.0); // unknown, not zero
        }
    }
}
