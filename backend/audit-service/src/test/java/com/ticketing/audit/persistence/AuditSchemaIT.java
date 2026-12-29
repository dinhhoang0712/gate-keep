package com.ticketing.audit.persistence;

import com.ticketing.audit.contract.ContractException;
import com.ticketing.audit.contract.EnvelopeVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** WP12-02: schema, migrations, append-only protection with the ACTUAL runtime role, role separation, idempotent failures, Actuator. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuditSchemaIT {
    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupport.register(r);
    }

    @Autowired JdbcTemplate jdbc; // runs as audit_app
    @Autowired AuditEventRepository events;
    @Autowired IngestionFailureRepository failures;
    @Autowired TestRestTemplate http;

    private final EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);

    private EnvelopeVerifier.Verified fixture(String name) throws Exception {
        return verifier.verify(Files.readString(Path.of("..", "..", "docs", "qa", "centralized-audit", "fixtures", "valid", name)));
    }

    private static String sqlState(Throwable t) {
        while (t != null) {
            if (t instanceof SQLException e) {
                return e.getSQLState();
            }
            t = t.getCause();
        }
        return "none";
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    // ---------------------------------------------------------------- migrations and schema

    @Test
    void flywayAppliedBothMigrationsAsTheMigrationRoleAndTheFiveCentralTablesExist() throws Exception {
        // the runtime role must NOT be able to read the migration history; the owner reads it
        assertThatThrownBy(() -> jdbc.queryForList("SELECT version FROM flyway_schema_history", String.class)).satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
        try (Connection owner = AuditPostgresSupport.as("audit_migrator", AuditPostgresSupport.MIGRATOR_PW); Statement st = owner.createStatement();
             var rs = st.executeQuery("SELECT version, success FROM flyway_schema_history ORDER BY installed_rank")) {
            List<String> v = new ArrayList<>();
            while (rs.next()) {
                assertThat(rs.getBoolean(2)).isTrue();
                v.add(rs.getString(1));
            }
            assertThat(v).containsExactly("1", "2", "3", "4");
        } catch (SQLException e) {
            throw new AssertionError(e);
        }
        assertThat(jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename LIKE 'audit_%' ORDER BY 1", String.class))
                .containsExactly("audit_discrepancy_reviews", "audit_events", "audit_ingestion_failures", "audit_leases", "audit_reconciliation_items", "audit_reconciliation_runs", "audit_source_checkpoints");
        assertThat(jdbc.queryForObject("SELECT tableowner FROM pg_tables WHERE tablename = 'audit_events'", String.class)).isEqualTo("audit_migrator");
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("audit_app");
    }

    // ---------------------------------------------------------------- append-only with the real runtime role

    @Test
    void theRuntimeRoleCanInsertAndSelectButNeverUpdateDeleteTruncateOrChangeTheSchema() throws Exception {
        assertThat(events.insertIfAbsent(fixture("role-changed.json"), "audit.events.identity.v1", 0, 1L)).isEqualTo(AuditEventRepository.Result.INSERTED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'ROLE_CHANGED'", Long.class)).isGreaterThanOrEqualTo(1);
        try (Connection app = AuditPostgresSupport.as("audit_app", AuditPostgresSupport.APP_PW)) {
            app.setAutoCommit(true);
            for (String sql : List.of("UPDATE audit_events SET outcome = 'FAILURE'", "DELETE FROM audit_events", "TRUNCATE audit_events",
                    "ALTER TABLE audit_events ADD COLUMN x INT", "DROP TABLE audit_events", "CREATE TABLE audit_x (a INT)",
                    "DROP TRIGGER trg_audit_events_no_update_delete ON audit_events", "ALTER TABLE audit_events DISABLE TRIGGER ALL")) {
                assertThatThrownBy(() -> exec(app, sql)).as(sql).satisfies(e -> assertThat(sqlState(e)).as(sql).isEqualTo("42501")); // insufficient_privilege
            }
        }
    }

    @Test
    void evenTheTableOwnerCannotUpdateDeleteOrTruncateWhileTheTriggersExist() throws Exception {
        events.insertIfAbsent(fixture("device-revoked.json"), "audit.events.ticketing.v1", 0, 2L);
        try (Connection owner = AuditPostgresSupport.as("audit_migrator", AuditPostgresSupport.MIGRATOR_PW)) {
            for (String sql : List.of("UPDATE audit_events SET outcome = 'FAILURE'", "DELETE FROM audit_events", "TRUNCATE audit_events")) {
                assertThatThrownBy(() -> exec(owner, sql)).as(sql).satisfies(e -> assertThat(sqlState(e)).as(sql).isEqualTo("23001")); // restrict_violation
            }
        }
    }

    @Test
    void readOnlyMaintenanceAndRoleSeparation() throws Exception {
        try (Connection ro = AuditPostgresSupport.as("audit_readonly", AuditPostgresSupport.RO_PW)) {
            exec(ro, "SELECT count(*) FROM audit_events");
            assertThatThrownBy(() -> exec(ro, "INSERT INTO audit_ingestion_failures (kind) VALUES ('UNEXPECTED_ERROR')"))
                    .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
            assertThatThrownBy(() -> exec(ro, "DELETE FROM audit_events")).satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
        }
        for (String table : List.of("audit_events", "audit_ingestion_failures", "audit_source_checkpoints", "audit_reconciliation_runs", "audit_reconciliation_items")) {
            for (String priv : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE")) {
                assertThat(jdbc.queryForObject("SELECT has_table_privilege('audit_maint', ?, ?)", Boolean.class, table, priv)).as("audit_maint " + priv + " " + table).isFalse();
            }
            assertThat(jdbc.queryForObject("SELECT has_table_privilege('audit_app', ?, 'DELETE')", Boolean.class, table)).as("audit_app DELETE " + table).isFalse();
            assertThat(jdbc.queryForObject("SELECT has_table_privilege('audit_app', ?, 'TRUNCATE')", Boolean.class, table)).as("audit_app TRUNCATE " + table).isFalse();
        }
        assertThat(jdbc.queryForObject("SELECT rolcanlogin FROM pg_roles WHERE rolname = 'audit_maint'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT rolsuper OR rolcreaterole OR rolcreatedb FROM pg_roles WHERE rolname = 'audit_app'", Boolean.class)).isFalse();
    }

    // ---------------------------------------------------------------- idempotent persistence (E-14 as a test against the real code)

    @Test
    void repeatedAndConcurrentDeliveryOfOneEventYieldsOneRowAndNeverRewritesIt() throws Exception {
        EnvelopeVerifier.Verified v = fixture("admission-accepted.json");
        UUID id = UUID.fromString((String) v.envelope().get("eventId"));
        int threads = 16;
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<AuditEventRepository.Result>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(ex.submit(() -> {
                go.await();
                return events.insertIfAbsent(v, "audit.events.ticketing.v1", 1, 5L);
            }));
        }
        go.countDown();
        List<AuditEventRepository.Result> results = new ArrayList<>();
        for (Future<AuditEventRepository.Result> f : fs) {
            results.add(f.get());
        }
        ex.shutdown();
        assertThat(results.stream().filter(r -> r == AuditEventRepository.Result.INSERTED)).hasSize(1);
        assertThat(results.stream().filter(r -> r == AuditEventRepository.Result.DUPLICATE)).hasSize(threads - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, id)).isEqualTo(1);
        String before = jdbc.queryForObject("SELECT md5(row(e.*)::text) FROM audit_events e WHERE event_id = ?", String.class, id);
        // same event id, different fingerprint => CONFLICT; the stored row is untouched
        EnvelopeVerifier.Verified forged = new EnvelopeVerifier.Verified(v.envelope(), v.canonicalWithoutFingerprint(), "f".repeat(64));
        assertThat(events.insertIfAbsent(forged, "audit.events.ticketing.v1", 1, 6L)).isEqualTo(AuditEventRepository.Result.CONFLICT);
        assertThat(jdbc.queryForObject("SELECT md5(row(e.*)::text) FROM audit_events e WHERE event_id = ?", String.class, id)).isEqualTo(before);
    }

    @Test
    void aDifferentEventReusingASourceSequenceIsASeqCollisionAndWritesNothing() throws Exception {
        EnvelopeVerifier.Verified a = fixture("offline-provisional-observation.json");
        events.insertIfAbsent(a, "audit.events.ticketing.v1", 0, 20L);
        EnvelopeVerifier.Verified b = fixture("unicode-and-escapes.json"); // other event id; force the same (source_service, source_seq)
        var m = new java.util.LinkedHashMap<>(b.envelope());
        m.put("sourceService", a.envelope().get("sourceService"));
        m.put("sourceSeq", a.envelope().get("sourceSeq"));
        long before = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);
        assertThat(events.insertIfAbsent(new EnvelopeVerifier.Verified(m, b.canonicalWithoutFingerprint(), b.fingerprint()), "audit.events.ticketing.v1", 0, 21L))
                .isEqualTo(AuditEventRepository.Result.SEQ_COLLISION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).isEqualTo(before);
    }

    @Test
    void ingestionFailuresAggregateOnTheApprovedKeyAndOnlyAllowedColumnsMayChange() throws Exception {
        UUID id = UUID.randomUUID();
        String fp = "a".repeat(64);
        int threads = 16;
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(ex.submit(() -> {
                go.await();
                failures.recordForEvent(id, "INTEGRITY_CONFLICT", "ticketing-platform", "FINGERPRINT_CONFLICT", fp, "b".repeat(64), "audit.events.ticketing.v1", 0, 9L);
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) {
            f.get();
        }
        ex.shutdown();
        assertThat(jdbc.queryForList("SELECT occurrences FROM audit_ingestion_failures WHERE event_id = ?", Integer.class, id)).containsExactly(threads);
        // another incoming fingerprint for the same event is a separate failure; same kind+fingerprint never adds a row
        failures.recordForEvent(id, "INTEGRITY_CONFLICT", "ticketing-platform", "FINGERPRINT_CONFLICT", "c".repeat(64), "b".repeat(64), null, null, null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE event_id = ?", Long.class, id)).isEqualTo(2);
        // events without an id aggregate on the Kafka coordinates
        failures.recordWithoutEvent("DESERIALIZATION", null, "SYNTAX", "audit.events.identity.v1", 2, 77L);
        failures.recordWithoutEvent("DESERIALIZATION", null, "SYNTAX", "audit.events.identity.v1", 2, 77L);
        assertThat(jdbc.queryForObject("SELECT occurrences FROM audit_ingestion_failures WHERE kafka_offset = 77 AND event_id IS NULL", Integer.class)).isEqualTo(2);
        try (Connection app = AuditPostgresSupport.as("audit_app", AuditPostgresSupport.APP_PW)) {
            app.setAutoCommit(true);
            exec(app, "UPDATE audit_ingestion_failures SET resolved_at = now(), resolved_by = 'ops', resolution_note = 'checked' WHERE event_id = '" + id + "'");
            for (String sql : List.of("UPDATE audit_ingestion_failures SET kind = 'UNEXPECTED_ERROR'", "UPDATE audit_ingestion_failures SET incoming_fingerprint = repeat('d', 64)",
                    "DELETE FROM audit_ingestion_failures", "TRUNCATE audit_ingestion_failures")) {
                assertThatThrownBy(() -> exec(app, sql)).as(sql).satisfies(e -> assertThat(sqlState(e)).as(sql).isEqualTo("42501"));
            }
        }
        try (Connection owner = AuditPostgresSupport.as("audit_migrator", AuditPostgresSupport.MIGRATOR_PW)) {
            for (String sql : List.of("UPDATE audit_ingestion_failures SET kind = 'UNEXPECTED_ERROR'", "UPDATE audit_ingestion_failures SET occurrences = 0 WHERE occurrences > 1",
                    "DELETE FROM audit_ingestion_failures", "TRUNCATE audit_ingestion_failures")) {
                assertThatThrownBy(() -> exec(owner, sql)).as(sql).satisfies(e -> assertThat(sqlState(e)).as(sql).isIn("23001", "23514"));
            }
        }
    }

    @Test
    void aRejectedEnvelopeNeverReachesTheTable() {
        long before = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);
        assertThatThrownBy(() -> verifier.verify("{\"eventId\":\"x\"}")).isInstanceOf(ContractException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).isEqualTo(before);
    }

    // ---------------------------------------------------------------- Actuator

    @Test
    void healthAndProbesAreUpAndSensitiveEndpointsAreNotExposed() {
        assertThat(http.getForEntity("/actuator/health", String.class).getBody()).contains("\"status\":\"UP\"");
        assertThat(http.getForEntity("/actuator/health/liveness", String.class).getBody()).contains("UP");
        assertThat(http.getForEntity("/actuator/health/readiness", String.class).getBody()).contains("UP");
        assertThat(http.getForEntity("/actuator/env", String.class).getStatusCode().value()).isIn(401, 403, 404); // never served
        assertThat(http.getForEntity("/actuator/heapdump", String.class).getStatusCode().value()).isIn(401, 403, 404);
    }
}
