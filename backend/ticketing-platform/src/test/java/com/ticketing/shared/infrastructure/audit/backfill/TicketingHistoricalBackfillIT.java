package com.ticketing.shared.infrastructure.audit.backfill;

import com.ticketing.audit.contract.HistoricalImport;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import com.ticketing.shared.infrastructure.audit.JdbcAuditRecorder;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WP12-12 historical import of Ticketing's legacy evidence (checkin_records, payment_dispositions, checkin_devices) against a real PostgreSQL
 * (isolated Testcontainer): original timestamps, no invented actors, reuse of the live deterministic ids (no double events), exclusion of
 * data that is not an audit fact, idempotency, dry-run purity, interruption recovery and conflict detection.
 */
class TicketingHistoricalBackfillIT {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static HikariDataSource ds;
    private static JdbcTemplate jdbc;
    private static PlatformTransactionManager tm;
    private static JdbcAuditRecorder recorder;

    private static final UUID EVENT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID TICKET = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final UUID DEVICE = UUID.fromString("cccccccc-0000-0000-0000-000000000001");
    private static final UUID CASE = UUID.fromString("dddddddd-0000-0000-0000-000000000001");
    private static final UUID PAYMENT = UUID.fromString("eeeeeeee-0000-0000-0000-000000000001");
    private static final UUID RESERVATION = UUID.fromString("ffffffff-0000-0000-0000-000000000001");

    @BeforeAll
    static void start() {
        PG.start();
        Flyway.configure().dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").load().migrate();
        ds = new HikariDataSource();
        ds.setJdbcUrl(PG.getJdbcUrl());
        ds.setUsername(PG.getUsername());
        ds.setPassword(PG.getPassword());
        ds.setMaximumPoolSize(3);
        jdbc = new JdbcTemplate(ds);
        tm = new DataSourceTransactionManager(ds);
        recorder = new JdbcAuditRecorder(jdbc, tm, null, new SimpleMeterRegistry(), 32768, true);
    }

    @AfterAll
    static void stop() {
        ds.close();
        PG.stop();
    }

    @BeforeEach
    void clean() {
        // replica role: constraints and the append-only triggers are not fired while the fixtures are reset
        jdbc.execute("SET session_replication_role = replica");
        for (String t : new String[]{"audit_delivery_state", "audit_source_event", "payment_dispositions", "payment_financial_cases", "checkin_records", "checkin_devices"}) {
            jdbc.execute("DELETE FROM " + t);
        }
    }

    private void legacy() {
        // one accepted admission, one rejection for a revoked device (no device identity), one duplicate, one record without an outcome-bearing device
        jdbc.update("INSERT INTO checkin_records (ticket_id, event_id, device_id, idempotency_key, server_received_at, outcome, created_at, entry_no, request_fingerprint) "
                + "VALUES (?, ?, ?, ?, now(), 'ACCEPTED', '2025-06-01T10:00:00Z', 1, ?)", TICKET, EVENT, DEVICE, UUID.randomUUID(), "f".repeat(64));
        jdbc.update("INSERT INTO checkin_records (ticket_id, event_id, device_id, idempotency_key, server_received_at, outcome, created_at) "
                + "VALUES (?, ?, ?, ?, now(), 'DEVICE_REVOKED', '2025-06-01T10:01:00Z')", TICKET, EVENT, DEVICE, UUID.randomUUID());
        jdbc.update("INSERT INTO checkin_records (ticket_id, event_id, device_id, idempotency_key, server_received_at, outcome, created_at) "
                + "VALUES (?, ?, ?, ?, now(), 'DUPLICATE', '2025-06-01T10:02:00Z')", TICKET, EVENT, DEVICE, UUID.randomUUID());
        jdbc.update("INSERT INTO checkin_records (ticket_id, event_id, device_id, idempotency_key, server_received_at, outcome, created_at) "
                + "VALUES (NULL, NULL, NULL, ?, now(), 'INVALID_SIGNATURE', '2025-06-01T10:03:00Z')", UUID.randomUUID());
        jdbc.update("INSERT INTO payment_financial_cases (case_id, payment_request_id, reservation_id, case_type, severity, provider_environment, ack_due_at, action_due_at, summary) "
                + "VALUES (?, ?, ?, 'REFUND_REQUIRED_OBLIGATION', 'HIGH', 'MOCK_SIMULATED', now(), now(), 'x')", CASE, PAYMENT, RESERVATION);
        d("SYSTEM_OPENED", "system", "SYSTEM", "OPEN", "OPEN", "2025-07-01T09:00:00Z");
        d("ACKNOWLEDGE", "ops@example.com", "ADMIN", "OPEN", "ACKNOWLEDGED", "2025-07-01T10:00:00Z");
        d("RECORD_ACTION", "ops@example.com", "ADMIN", "ACKNOWLEDGED", "ACTION_RECORDED", "2025-07-01T11:00:00Z");
        d("SYSTEM_CLOSED", "system", "SYSTEM", "ACTION_RECORDED", "CLOSED", "2025-07-01T12:00:00Z");
        jdbc.update("INSERT INTO checkin_devices (device_id, label, event_id, status, api_key_hash, created_at, revoked_at, revoked_by, revoked_by_user_id) "
                + "VALUES (?, 'gate', ?, 'REVOKED', 'h1', '2025-05-01T08:00:00Z', '2025-05-02T08:00:00Z', 'boss@example.com', ?)", DEVICE, EVENT,
                UUID.fromString("99999999-0000-0000-0000-000000000009"));
        jdbc.update("INSERT INTO checkin_devices (device_id, label, event_id, status, api_key_hash, created_at) VALUES (gen_random_uuid(), 'gate2', ?, 'ACTIVE', 'h2', '2025-05-03T08:00:00Z')", EVENT);
    }

    private void d(String action, String actor, String role, String prev, String next, String ts) {
        jdbc.update("INSERT INTO payment_dispositions (case_id, action, actor, actor_role, occurred_at, previous_state, new_state) VALUES (?, ?, ?, ?, ?::timestamptz, ?, ?)",
                CASE, action, actor, role, ts, prev, next);
    }

    private TicketingHistoricalBackfill tool(JdbcAuditRecorder r) {
        return new TicketingHistoricalBackfill(jdbc, r, 3, 0);
    }

    private long ledger() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class);
    }

    private String env(String where) {
        return jdbc.queryForObject("SELECT envelope::text FROM audit_source_event WHERE " + where, String.class).replace(" ", "");
    }

    @Test
    void dryRunIsPureAndTheExecutionMatchesItExactly() {
        legacy();
        var dry = tool(recorder).run(true);
        assertThat(ledger()).isZero();
        assertThat(dry.get("checkin_records", "scanned")).isEqualTo(4);
        assertThat(dry.get("checkin_records", "WOULD_INSERT")).isEqualTo(4);
        assertThat(dry.get("payment_dispositions", "WOULD_INSERT")).isEqualTo(4);
        assertThat(dry.get("checkin_devices", "WOULD_INSERT")).isEqualTo(3);   // 2 registrations + 1 revocation
        var run = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(11);
        assertThat(run.get("checkin_records", "INSERTED") + run.get("payment_dispositions", "INSERTED") + run.get("checkin_devices", "INSERTED")).isEqualTo(11);
        for (String s : new String[]{"checkin_records", "payment_dispositions", "checkin_devices"}) {
            assertThat(digest(dry.toJson(), s)).isEqualTo(digest(run.toJson(), s));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PENDING'", Long.class)).isEqualTo(11);
    }

    private static String digest(String json, String source) {
        int i = json.indexOf("\"" + source + "\"");
        int j = json.indexOf("eligibleEventIdsSha256\":\"", i) + "eligibleEventIdsSha256\":\"".length();
        return json.substring(j, j + 64);
    }

    @Test
    void aDryRunIsReadOnlyBecauseTheDatabaseRefusesEveryWrite() {
        legacy();
        jdbc.execute("CREATE OR REPLACE FUNCTION qa_refuse_write() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'qa: write refused'; END $$");
        jdbc.execute("CREATE TRIGGER qa_no_write_event BEFORE INSERT ON audit_source_event FOR EACH ROW EXECUTE FUNCTION qa_refuse_write()");
        jdbc.execute("CREATE TRIGGER qa_no_write_state BEFORE INSERT ON audit_delivery_state FOR EACH ROW EXECUTE FUNCTION qa_refuse_write()");
        // the fixture reset runs with session_replication_role=replica on a pooled connection: ENABLE ALWAYS makes the guard fire regardless
        jdbc.execute("ALTER TABLE audit_source_event ENABLE ALWAYS TRIGGER qa_no_write_event");
        jdbc.execute("ALTER TABLE audit_delivery_state ENABLE ALWAYS TRIGGER qa_no_write_state");
        try {
            long seqBefore = jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class);
            var dry = tool(recorder).run(true);
            assertThat(dry.get("checkin_records", "WOULD_INSERT")).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class)).isEqualTo(seqBefore);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> tool(recorder).run(false)).hasMessageContaining("write refused");
        } finally {
            jdbc.execute("DROP TRIGGER qa_no_write_event ON audit_source_event");
            jdbc.execute("DROP TRIGGER qa_no_write_state ON audit_delivery_state");
            jdbc.execute("DROP FUNCTION qa_refuse_write()");
        }
        assertThat(ledger()).isZero();
    }

    @Test
    void timestampsActorsAndOutcomesAreOnlyWhatTheLegacyRowProves() {
        legacy();
        tool(recorder).run(false);
        String accepted = env("envelope->>'action' = 'ADMISSION_ACCEPTED'");
        assertThat(accepted).contains("\"occurredAt\":\"2025-06-01T10:00:00.000Z\"").contains("\"type\":\"DEVICE\"").contains(DEVICE.toString())
                .contains("\"outcome\":\"SUCCESS\"").contains("\"entry_no\":1").contains("\"actor_state\":\"DEVICE_RECORDED\"").contains("\"legacy_source\":\"checkin_records\"");
        String revoked = env("envelope->>'action' = 'ADMISSION_REJECTED_UNAUTHENTICATED'");
        assertThat(revoked).contains("\"type\":\"UNAUTHENTICATED\"").contains("\"reasonCode\":\"DEVICE_REVOKED\"").contains("\"outcome\":\"DENIED\"")
                .doesNotContain(DEVICE.toString().replace(" ", "") + "\"," + "\"authorizedRoles");
        assertThat(env("envelope->>'action' = 'ADMISSION_DUPLICATE'")).contains("\"reasonCode\":\"DUPLICATE\"");
        assertThat(env("envelope->>'action' = 'ADMISSION_REJECTED' AND envelope->>'reasonCode' = 'INVALID_SIGNATURE'")).contains("\"id\":null");

        String ack = env("envelope->>'action' = 'FINANCIAL_CASE_ACKNOWLEDGED'");
        assertThat(ack).contains("\"occurredAt\":\"2025-07-01T10:00:00.000Z\"").contains("\"type\":\"USER\"").contains("\"actor_state\":\"UNKNOWN_LEGACY_ACTOR\"")
                .doesNotContain("ops@example.com");
        assertThat(env("envelope->>'action' = 'FINANCIAL_CASE_OPENED'")).contains("\"type\":\"SYSTEM\"").contains("\"case_type\":\"REFUND_REQUIRED_OBLIGATION\"");
        assertThat(env("envelope->>'action' = 'FINANCIAL_CASE_DISPOSITION' AND envelope->'metadata'->>'disposition_action' = 'RECORD_ACTION'"))
                .contains("\"actor_state\":\"UNKNOWN_LEGACY_ACTOR\"").doesNotContain("ops@example.com");
        assertThat(env("envelope->>'action' = 'DEVICE_REVOKED'")).contains("\"actor_state\":\"RECORDED_IDENTIFIER\"").contains("99999999-0000-0000-0000-000000000009")
                .doesNotContain("boss@example.com");
        assertThat(env("envelope->>'action' = 'DEVICE_REGISTERED' AND envelope->'resource'->>'id' = '" + DEVICE + "'")).contains("\"actor_state\":\"UNKNOWN_LEGACY_ACTOR\"");
    }

    @Test
    void factsThatTheLivePathAlreadyRecordedAreNeverDoubled() {
        legacy();
        long recordId = jdbc.queryForObject("SELECT id FROM checkin_records WHERE outcome = 'ACCEPTED'", Long.class);
        // the live path: same deterministic id, recorded when the admission happened
        new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordOnce(AuditIds.transition("CHECKIN_RECORD", recordId, "ADMISSION"),
                AuditFact.success("ADMISSION_ACCEPTED", AuditActor.device(DEVICE), "ADMISSION", TICKET).scope(EVENT).after("entry_no", 1, "outcome", "ACCEPTED")
                        .metadata("record_id", recordId, "ticket_id", TICKET, "legacy_source", "checkin_records", "legacy_id", recordId).build()));
        // a live human disposition that links its legacy row (random id)
        long dispo = jdbc.queryForObject("SELECT disposition_id FROM payment_dispositions WHERE action = 'RECORD_ACTION'", Long.class);
        new TransactionTemplate(tm).executeWithoutResult(s -> recorder.record(AuditFact.success("FINANCIAL_CASE_DISPOSITION", AuditActor.user(UUID.randomUUID(), java.util.List.of("ADMIN"), "JWT"),
                "FINANCIAL_CASE", CASE).before("state", "ACKNOWLEDGED").after("state", "ACTION_RECORDED")
                .metadata("disposition_id", dispo, "disposition_action", "RECORD_ACTION", "payment_request_id", PAYMENT, "legacy_source", "payment_dispositions", "legacy_id", dispo).build()));
        long before = ledger();
        var m = tool(recorder).run(false);
        assertThat(m.get("checkin_records", "ALREADY_PRESENT")).isEqualTo(1);
        assertThat(m.get("payment_dispositions", "ALREADY_PRESENT_LINKED_LIVE")).isEqualTo(1);
        assertThat(ledger()).isEqualTo(before + 11 - 2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = 'ADMISSION_ACCEPTED'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope->'metadata'->>'disposition_action' = 'RECORD_ACTION'", Long.class)).isEqualTo(1);
    }

    @Test
    void rerunsAreIdempotentAndAnInterruptedRunResumes() {
        legacy();
        AtomicInteger calls = new AtomicInteger();
        JdbcAuditRecorder crashing = new JdbcAuditRecorder(jdbc, tm, null, new SimpleMeterRegistry(), 32768, true) {
            @Override
            public HistoricalImport.Result recordHistorical(UUID id, Instant at, AuditFact f, boolean dry) {
                if (calls.incrementAndGet() == 7) {
                    throw new IllegalStateException("simulated crash");
                }
                return super.recordHistorical(id, at, f, dry);
            }
        };
        assertThatThrownBy(() -> tool(crashing).run(false)).hasMessageContaining("simulated crash");
        assertThat(ledger()).isEqualTo(6);
        var resumed = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(11);
        long seq = jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class);
        var again = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(11);
        assertThat(again.get("checkin_records", "ALREADY_PRESENT") + again.get("payment_dispositions", "ALREADY_PRESENT") + again.get("checkin_devices", "ALREADY_PRESENT")).isEqualTo(11);
        assertThat(jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class)).isEqualTo(seq);
        assertThat(resumed.get("checkin_records", "ALREADY_PRESENT") + resumed.get("payment_dispositions", "ALREADY_PRESENT") + resumed.get("checkin_devices", "ALREADY_PRESENT")).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT event_id) FROM audit_source_event", Long.class)).isEqualTo(11);
    }

    @Test
    void anIdThatAlreadyDescribesADifferentFactIsAConflict() {
        legacy();
        long recordId = jdbc.queryForObject("SELECT id FROM checkin_records WHERE outcome = 'ACCEPTED'", Long.class);
        UUID id = AuditIds.transition("CHECKIN_RECORD", recordId, "ADMISSION");
        new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordOnce(id,
                AuditFact.success("ADMISSION_ACCEPTED", AuditActor.device(DEVICE), "ADMISSION", UUID.randomUUID()).after("entry_no", 1, "outcome", "ACCEPTED").build()));
        var m = tool(recorder).run(false);
        assertThat(m.get("checkin_records", "CONFLICT")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT envelope->'resource'->>'id' FROM audit_source_event WHERE event_id = ?", String.class, id)).isNotEqualTo(TICKET.toString());
    }

    @Test
    void theLegacyTablesStayExactlyAsTheyWere() {
        legacy();
        String before = jdbc.queryForObject("SELECT md5(string_agg(c::text, '|' ORDER BY id)) FROM checkin_records c", String.class)
                + jdbc.queryForObject("SELECT md5(string_agg(d::text, '|' ORDER BY disposition_id)) FROM payment_dispositions d", String.class);
        tool(recorder).run(false);
        String after = jdbc.queryForObject("SELECT md5(string_agg(c::text, '|' ORDER BY id)) FROM checkin_records c", String.class)
                + jdbc.queryForObject("SELECT md5(string_agg(d::text, '|' ORDER BY disposition_id)) FROM payment_dispositions d", String.class);
        assertThat(after).isEqualTo(before);
    }
}
