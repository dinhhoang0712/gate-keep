package com.ticketing;

import com.ticketing.checkin.application.service.GetCheckinAnalyticsApplicationService;
import com.ticketing.reporting.application.EventAnalyticsService;
import com.ticketing.reporting.application.EventReportService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BATCH-11 SQL performance evidence (WP11-07) on an isolated PostgreSQL with a synthetic volume far above the release reference workload
 * (PD-10: 10 events x 100 tickets): 1 hot event with 40,000 tickets / 20,000 payments / 60,000 scan records / 5,000 offline observations, plus 20
 * neighbour events. Times the real service methods (median of 5, warm) and records the EXPLAIN (ANALYZE, BUFFERS) of the heaviest statements.
 * The output file is evidence, not a pass/fail oracle beyond a generous latency ceiling. Set -Dbatch11.evidence=<dir> to write it.
 */
class Batch11QueryPlanIT {

    @Test
    void reportingQueriesStayFastAtTwoOrdersOfMagnitudeAboveTheReferenceWorkload() throws Exception {
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))) {
            pg.start();
            Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
            UUID hot = seed(jdbc);

            EventReportService report = new EventReportService(jdbc);
            EventAnalyticsService analytics = new EventAnalyticsService(jdbc);
            GetCheckinAnalyticsApplicationService checkin = new GetCheckinAnalyticsApplicationService(jdbc);
            StringBuilder out = new StringBuilder("# BATCH-11 query performance evidence (synthetic volume, isolated PostgreSQL 16)\n\n");
            out.append("rows: tickets=").append(jdbc.queryForObject("SELECT count(*) FROM tickets", Long.class))
                    .append(" payments=").append(jdbc.queryForObject("SELECT count(*) FROM payment_requests", Long.class))
                    .append(" checkin_records=").append(jdbc.queryForObject("SELECT count(*) FROM checkin_records", Long.class))
                    .append(" offline_observations=").append(jdbc.queryForObject("SELECT count(*) FROM offline_observations", Long.class)).append("\n\n");
            out.append("| service call | median ms (5 runs) |\n|---|---|\n");
            long worst = 0;
            worst = Math.max(worst, time(out, "EventReportService.report", () -> report.report(hot)));
            worst = Math.max(worst, time(out, "EventAnalyticsService.analytics(30d, compare)", () -> analytics.analytics(hot, 30, "Asia/Ho_Chi_Minh", true)));
            worst = Math.max(worst, time(out, "GetCheckinAnalyticsApplicationService.getAnalytics", () -> checkin.getAnalytics(hot)));
            worst = Math.max(worst, time(out, "writePaymentsCsv (20,000 rows)", () -> { report.writePaymentsCsv(hot, new StringWriter()); return null; }));
            out.append("\n## EXPLAIN (ANALYZE, BUFFERS)\n");
            explain(jdbc, out, "finance CTE (report)", """
                    WITH rt AS (SELECT t.reservation_id, count(*) AS n, max(tt.price_cents) AS unit, max(tt.bundle_size) AS bundle
                                FROM tickets t JOIN ticket_types tt ON tt.ticket_type_id = t.ticket_type_id
                                WHERE t.event_id = '%1$s' AND t.source = 'PURCHASE' AND t.reservation_id IS NOT NULL GROUP BY t.reservation_id)
                    SELECT p.provider, p.provider_environment, p.status, count(*), SUM(p.amount_cents), SUM((rt.n / rt.bundle) * rt.unit)
                    FROM payment_requests p JOIN rt ON rt.reservation_id = p.reservation_id GROUP BY 1,2,3""".formatted(hot));
            explain(jdbc, out, "check-in offline-confirmed accepted (driven from observations)", """
                    SELECT c.device_id, count(DISTINCT c.id) FROM offline_observations o JOIN checkin_records c ON c.id = o.checkin_record_id
                    WHERE o.event_id = '%1$s' AND c.event_id = '%1$s' AND c.outcome = 'ACCEPTED' GROUP BY c.device_id""".formatted(hot));
            explain(jdbc, out, "REJECTED alternative kept for the record: per-accepted-row EXISTS over observations", """
                    SELECT count(*) FILTER (WHERE EXISTS (SELECT 1 FROM offline_observations o WHERE o.checkin_record_id = c.id))
                    FROM checkin_records c WHERE c.event_id = '%1$s' AND c.outcome = 'ACCEPTED'""".formatted(hot));
            explain(jdbc, out, "eligible vs attended", """
                    SELECT count(*), count(*) FILTER (WHERE EXISTS (SELECT 1 FROM checkin_records c WHERE c.ticket_id = t.ticket_id AND c.event_id = t.event_id AND c.outcome = 'ACCEPTED'))
                    FROM tickets t WHERE t.event_id = '%1$s' AND t.status = 'ISSUED'""".formatted(hot));
            String dir = System.getProperty("batch11.evidence");
            if (dir != null) {
                Files.writeString(Path.of(dir, "query-performance.md"), out.toString());
            }
            assertThat(worst).as("slowest reporting call, ms").isLessThan(3000);
        }
    }

    static UUID seed(JdbcTemplate jdbc) {
        UUID hot = UUID.randomUUID();
        jdbc.update("INSERT INTO events(event_id, name, starts_at, ends_at, status) SELECT ?, 'hot', now() + interval '1 day', now() + interval '2 day', 'PUBLISHED'", hot);
        jdbc.update("INSERT INTO events(event_id, name, starts_at, ends_at, status) SELECT gen_random_uuid(), 'n' || g, now() + interval '1 day', now() + interval '2 day', 'PUBLISHED' FROM generate_series(1,20) g");
        jdbc.update("INSERT INTO ticket_types(ticket_type_id, event_id, name, price_cents, quota, valid_from, valid_until) SELECT gen_random_uuid(), event_id, 'T', 100000, 1000000, now(), now() + interval '2 day' FROM events");
        // 20,000 reservations x 2 tickets on the hot event; 400 reservations x 2 on each neighbour
        jdbc.execute("""
                CREATE TABLE res AS
                SELECT e.event_id, (SELECT ticket_type_id FROM ticket_types tt WHERE tt.event_id = e.event_id) AS ttype, gen_random_uuid() AS rid, g
                FROM events e, LATERAL generate_series(1, CASE WHEN e.name = 'hot' THEN 20000 ELSE 400 END) g""");
        jdbc.execute("""
                INSERT INTO tickets(ticket_id, ticket_type_id, event_id, holder_name, status, reservation_id, issued_at, valid_from, valid_until, price_cents, owner_email, root_ticket_id)
                SELECT t, ttype, event_id, 'Khách ' || g, 'ISSUED', rid, now(), now(), now() + interval '2 day', 100000, 'k' || g || '@example.com', t
                FROM (SELECT res.*, gen_random_uuid() AS t FROM res, generate_series(1,2)) x""");
        jdbc.execute("""
                INSERT INTO payment_requests(payment_request_id, reservation_id, amount_cents, status, provider, provider_environment, completed_at)
                SELECT gen_random_uuid(), rid, 200000, 'COMPLETED', 'MOCK', 'MOCK_SIMULATED', now() - (g % 30) * interval '1 day' FROM res""");
        jdbc.execute("""
                INSERT INTO checkin_records(ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome, entry_no)
                SELECT ticket_id, event_id, NULL, gen_random_uuid(), now(), now(), 'ACCEPTED', 1 FROM tickets WHERE event_id = (SELECT event_id FROM events WHERE name='hot') AND (id % 2 = 0)""");
        jdbc.execute("""
                INSERT INTO checkin_records(ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome)
                SELECT ticket_id, event_id, NULL, gen_random_uuid(), now(), now(), 'DUPLICATE' FROM tickets WHERE event_id = (SELECT event_id FROM events WHERE name='hot') AND (id % 4 = 0)""");
        jdbc.execute("""
                INSERT INTO checkin_records(ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome)
                SELECT NULL, event_id, NULL, gen_random_uuid(), now(), now(), 'DEVICE_REVOKED' FROM events, generate_series(1,10000) WHERE name = 'hot'""");
        // 5,000 offline observations of the hot event, each resolved to one of its ACCEPTED records
        jdbc.update("INSERT INTO checkin_devices(device_id, label, event_id, api_key_hash) VALUES ('00000000-0000-0000-0000-0000000000d1', 'Cổng offline', ?, 'hash-d1')", hot);
        jdbc.update("""
                INSERT INTO offline_designations(designation_id, event_id, device_id, authority_epoch, state, resolution, granted_by, granted_at, state_changed_at, closed_at, closed_by, closure_evidence_kind, closure_evidence_ref)
                VALUES ('00000000-0000-0000-0000-0000000000a1', ?, '00000000-0000-0000-0000-0000000000d1', 1, 'CLOSED', 'RECONCILED', 'x', now(), now(), now(), 'x', 'E1', 'e')""", hot);
        jdbc.execute("""
                INSERT INTO offline_sync_batches(batch_id, designation_id, device_id, items_digest, item_count, first_received_at)
                VALUES ('00000000-0000-0000-0000-0000000000b1', '00000000-0000-0000-0000-0000000000a1', '00000000-0000-0000-0000-0000000000d1', repeat('d', 64), 1, now())""");
        jdbc.update("""
                INSERT INTO offline_observations(idempotency_key, designation_id, device_id, event_id, authority_epoch, offline_seq, kind, local_decision, request_fingerprint,
                                                 ticket_id, client_checkin_at, server_received_at, batch_id, authoritative_outcome, checkin_record_id)
                SELECT gen_random_uuid(), '00000000-0000-0000-0000-0000000000a1', '00000000-0000-0000-0000-0000000000d1', event_id, 1, row_number() OVER (ORDER BY id),
                       'ADMISSION', 'PROVISIONAL_ADMIT', repeat('f', 64), ticket_id, now() - interval '10 minute', now(), '00000000-0000-0000-0000-0000000000b1', 'ACCEPTED', id
                FROM checkin_records WHERE event_id = ? AND outcome = 'ACCEPTED' ORDER BY id LIMIT 5000""", hot);
        jdbc.execute("ANALYZE");
        return hot;
    }

    static long time(StringBuilder out, String name, Supplier<Object> call) {
        List<Long> ms = new ArrayList<>();
        call.get(); // warm-up
        for (int i = 0; i < 5; i++) {
            long t0 = System.nanoTime();
            call.get();
            ms.add((System.nanoTime() - t0) / 1_000_000);
        }
        ms.sort(Long::compare);
        out.append("| ").append(name).append(" | ").append(ms.get(2)).append(" |\n");
        return ms.get(2);
    }

    static void explain(JdbcTemplate jdbc, StringBuilder out, String name, String sql) {
        out.append("\n### ").append(name).append("\n```\n");
        jdbc.queryForList("EXPLAIN (ANALYZE, BUFFERS) " + sql, String.class).forEach(l -> out.append(l).append('\n'));
        out.append("```\n");
    }
}
