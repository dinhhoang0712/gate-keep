package com.ticketing.shared.infrastructure.audit.relay;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;

/** Ledger gauges (no payload values): rows not yet PUBLISHED, age of the oldest such row, rows whose lease expired, rows at/over the attempt alert threshold. */
public class AuditLedgerMetrics {
    public AuditLedgerMetrics(JdbcTemplate jdbc, MeterRegistry registry, int attemptAlertThreshold) {
        Gauge.builder("audit_ledger_pending_total", () -> value(jdbc, "SELECT count(*) FROM audit_delivery_state WHERE status <> 'PUBLISHED'")).register(registry);
        Gauge.builder("audit_ledger_oldest_pending_seconds", () -> value(jdbc,
                "SELECT COALESCE(EXTRACT(EPOCH FROM now() - min(e.created_at)), 0) FROM audit_delivery_state d JOIN audit_source_event e USING (event_id) WHERE d.status <> 'PUBLISHED'")).register(registry);
        Gauge.builder("audit_ledger_expired_leases_total", () -> value(jdbc, "SELECT count(*) FROM audit_delivery_state WHERE status = 'CLAIMED' AND lease_expires_at < now()")).register(registry);
        Gauge.builder("audit_ledger_high_attempts_total", () -> value(jdbc, "SELECT count(*) FROM audit_delivery_state WHERE status <> 'PUBLISHED' AND attempts >= " + attemptAlertThreshold)).register(registry);
    }

    private static double value(JdbcTemplate jdbc, String sql) {
        try {
            Number n = jdbc.queryForObject(sql, Number.class);
            return n == null ? 0 : n.doubleValue();
        } catch (Exception e) {
            return Double.NaN;
        }
    }
}
