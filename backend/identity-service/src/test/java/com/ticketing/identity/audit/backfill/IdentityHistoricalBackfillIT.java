package com.ticketing.identity.audit.backfill;

import com.ticketing.audit.contract.HistoricalImport;
import com.ticketing.identity.audit.AuditActor;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import com.zaxxer.hikari.HikariDataSource;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WP12-12 historical import of Identity's legacy audit tables, against a real PostgreSQL (isolated Testcontainer, never a shared database):
 * eligibility, exclusion, original timestamps, explicit unknown actor, dry-run purity, idempotency, duplicate prevention against live events,
 * conflict detection, interrupted-run recovery and exact event-level verification.
 */
class IdentityHistoricalBackfillIT {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static HikariDataSource ds;
    private static JdbcTemplate jdbc;
    private static PlatformTransactionManager tm;
    private static IdentityAuditRecorder recorder;

    private static final UUID U1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID U2 = UUID.fromString("22222222-2222-2222-2222-222222222222");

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
        recorder = new IdentityAuditRecorder(jdbc, tm, 32768);
    }

    @AfterAll
    static void stop() {
        ds.close();
        PG.stop();
    }

    @BeforeEach
    void clean() {
        jdbc.execute("ALTER TABLE audit_source_event DISABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.execute("DELETE FROM audit_delivery_state");
        jdbc.execute("DELETE FROM audit_source_event");
        jdbc.execute("ALTER TABLE audit_source_event ENABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.execute("DELETE FROM admin_user_audit");
        jdbc.execute("DELETE FROM security_event");
    }

    private long adminRow(String action, String beforeRoles, String afterRoles, String beforeStatus, String afterStatus, String ts) {
        return jdbc.queryForObject("INSERT INTO admin_user_audit (actor_email, target_user_id, action, before_role_set, after_role_set, before_status, after_status, created_at) "
                + "VALUES ('boss@example.com', ?, ?, ?, ?, ?, ?, ?::timestamp) RETURNING id", Long.class, U1, action, beforeRoles, afterRoles, beforeStatus, afterStatus, ts);
    }

    private long secRow(String type, UUID user, String detail, String ts) {
        return jdbc.queryForObject("INSERT INTO security_event (event_type, subject_email, actor_user_id, detail, created_at) VALUES (?, 'x@example.com', ?, ?, ?::timestamp) RETURNING id",
                Long.class, type, user, detail, ts);
    }

    private IdentityHistoricalBackfill tool(IdentityAuditRecorder r) {
        return new IdentityHistoricalBackfill(jdbc, r, ZoneId.of("UTC"), 2, 0, false);
    }

    private void seedLegacy() {
        adminRow("ROLES", "[USER]", "[ADMIN, USER]", "ACTIVE", "ACTIVE", "2025-03-04 05:06:07.123");
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-05 10:00:00");
        adminRow("PASSWORD", null, null, null, null, "2025-03-06 10:00:00");       // unsupported action
        adminRow("STATUS", null, null, "ACTIVE", null, "2025-03-07 10:00:00");     // incomplete row
        secRow("ACCOUNT_LOCKOUT", U1, "Automatic failed-password policy", "2025-04-01 08:00:00");
        secRow("FINAL_ADMIN_PASSWORD_THROTTLE", U2, "Automatic failed-password policy", "2025-04-02 08:00:00");
        secRow("SOMETHING_ELSE", U1, null, "2025-04-03 08:00:00");                 // not a catalog action
        secRow("ACCOUNT_LOCKOUT", null, null, "2025-04-04 08:00:00");              // no subject
    }

    private long ledger() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class);
    }

    @Test
    void dryRunWritesNothingConsumesNoSequenceAndPredictsExactlyWhatExecutionDoes() {
        seedLegacy();
        long seqBefore = jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class);
        var dry = tool(recorder).run(true);
        assertThat(ledger()).isZero();
        assertThat(jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class)).isEqualTo(seqBefore);
        assertThat(dry.get("admin_user_audit", "scanned")).isEqualTo(4);
        assertThat(dry.get("admin_user_audit", "eligible")).isEqualTo(2);
        assertThat(dry.get("admin_user_audit", "WOULD_INSERT")).isEqualTo(2);
        assertThat(dry.get("admin_user_audit", "excluded:UNSUPPORTED_ACTION")).isEqualTo(1);
        assertThat(dry.get("admin_user_audit", "excluded:INCOMPLETE_LEGACY_ROW")).isEqualTo(1);
        assertThat(dry.get("security_event", "scanned")).isEqualTo(4);
        assertThat(dry.get("security_event", "eligible")).isEqualTo(2);
        assertThat(dry.get("security_event", "excluded:UNSUPPORTED_EVENT_TYPE")).isEqualTo(1);
        assertThat(dry.get("security_event", "excludedType:SOMETHING_ELSE")).isEqualTo(1);
        assertThat(dry.get("security_event", "excluded:NO_SUBJECT_USER_OR_TIME")).isEqualTo(1);

        var run = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(4);
        assertThat(run.get("admin_user_audit", "INSERTED")).isEqualTo(2);
        assertThat(run.get("security_event", "INSERTED")).isEqualTo(2);
        // the dry-run manifest and the execution agree on the exact set of events (digest of the sorted ids)
        assertThat(sourceDigest(dry.toJson(), "admin_user_audit")).isEqualTo(sourceDigest(run.toJson(), "admin_user_audit"));
        assertThat(sourceDigest(dry.toJson(), "security_event")).isEqualTo(sourceDigest(run.toJson(), "security_event"));
    }

    private static String sourceDigest(String json, String source) {
        int i = json.indexOf("\"" + source + "\"");
        int j = json.indexOf("eligibleEventIdsSha256\":\"", i) + "eligibleEventIdsSha256\":\"".length();
        return json.substring(j, j + 64);
    }

    @Test
    void importedEventsKeepOriginalTimestampsLegacyIdentityProvenanceAndAStatedUnknownActor() {
        long rolesId = adminRow("ROLES", "[USER]", "[ADMIN, USER]", "ACTIVE", "ACTIVE", "2025-03-04 05:06:07.123");
        long lockId = secRow("ACCOUNT_LOCKOUT", U1, "Automatic failed-password policy", "2025-04-01 08:00:00");
        tool(recorder).run(false);

        Map<String, Object> role = jdbc.queryForMap("SELECT envelope::text AS e, occurred_at FROM audit_source_event WHERE envelope->>'action' = 'ROLE_CHANGED'");
        String e = ((String) role.get("e")).replace(" ", "");
        assertThat(((Timestamp) role.get("occurred_at")).toInstant()).isEqualTo(Instant.parse("2025-03-04T05:06:07.123Z"));
        assertThat(e).contains("\"occurredAt\":\"2025-03-04T05:06:07.123Z\"")
                .contains("\"legacy_source\":\"admin_user_audit\"").contains("\"legacy_id\":" + rolesId)
                .contains("\"historical_import\":\"HISTORICAL_V1\"").contains("\"actor_state\":\"UNKNOWN_LEGACY_ACTOR\"")
                .contains("\"roles\":\"USER\"").contains("\"roles\":\"ADMIN,USER\"")
                .doesNotContain("boss@example.com");
        assertThat(jdbc.queryForObject("SELECT envelope->'actor'->>'type' || ':' || coalesce(envelope->'actor'->>'id','null') || ':' || (envelope->'actor'->>'roleSource') "
                + "FROM audit_source_event WHERE envelope->>'action' = 'ROLE_CHANGED'", String.class)).isEqualTo("USER:null:NONE");

        String lock = jdbc.queryForObject("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'ACCOUNT_LOCKED'", String.class).replace(" ", "");
        assertThat(lock).contains("\"type\":\"SYSTEM\"").contains("\"actor_state\":\"SYSTEM_BY_POLICY\"").contains("\"legacy_id\":" + lockId)
                .contains("\"trigger\":\"FAILED_PASSWORD_POLICY\"".replace(" ", "")).contains(U1.toString()).doesNotContain("x@example.com");
        // nothing was invented: no before/after value that the legacy row does not prove
        assertThat(lock).doesNotContain("failed_attempts").doesNotContain("sessions_revoked");
        // each imported event is ready for the relay
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PENDING'", Long.class)).isEqualTo(2);
    }

    @Test
    void repeatedExecutionIsIdempotentAndVerifyReportsCompleteness() {
        seedLegacy();
        tool(recorder).run(false);
        long first = ledger();
        long seq = jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class);
        var again = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(first);
        assertThat(again.get("admin_user_audit", "ALREADY_PRESENT")).isEqualTo(2);
        assertThat(again.get("security_event", "ALREADY_PRESENT")).isEqualTo(2);
        assertThat(again.get("admin_user_audit", "INSERTED") + again.get("security_event", "INSERTED")).isZero();
        assertThat(jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class)).as("a repeat burns no sequence values").isEqualTo(seq);
        var verify = tool(recorder).run(true);
        assertThat(verify.get("admin_user_audit", "WOULD_INSERT") + verify.get("security_event", "WOULD_INSERT") + verify.get("admin_user_audit", "CONFLICT")).isZero();
    }

    @Test
    void rowsAlreadyReferencedByALiveEventAreNeverImportedAgain() {
        long id = adminRow("ROLES", "[USER]", "[ADMIN]", "ACTIVE", "ACTIVE", "2026-01-02 03:04:05");
        // what the live path writes: a SUCCESS event that links the legacy row
        new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordInTransaction(
                AuditFact.of("ROLE_CHANGED", "SUCCESS", new AuditActor("USER", U2.toString(), List.of("ADMIN"), "SERVER_RESOLVED", "JWT"), "USER", U1.toString())
                        .before("roles", "USER").after("roles", "ADMIN").metadata("legacy_source", "admin_user_audit", "legacy_id", id).build()));
        var m = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "ALREADY_PRESENT_LINKED_LIVE")).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "eligible")).isZero();
    }

    @Test
    void anIdThatAlreadyDescribesADifferentFactIsAConflictAndNothingIsOverwritten() {
        long id = adminRow("ROLES", "[USER]", "[ADMIN]", "ACTIVE", "ACTIVE", "2026-01-02 03:04:05");
        UUID eventId = HistoricalImport.eventId("identity-service", "admin_user_audit", id);
        // plant an event with the deterministic id but another action/resource
        recorder.recordHistorical(eventId, Instant.parse("2026-01-01T00:00:00Z"),
                AuditFact.of("ACCOUNT_STATUS_CHANGED", "SUCCESS", AuditActor.system(), "USER", U2.toString()).before("status", "ACTIVE").after("status", "LOCKED")
                        .metadata("legacy_source", "admin_user_audit", "legacy_id", id, "historical_import", HistoricalImport.MARKER, "actor_state", HistoricalImport.ACTOR_SYSTEM_BY_POLICY).build(), false);
        var m = tool(recorder).run(false);
        assertThat(m.get("admin_user_audit", "CONFLICT")).isEqualTo(1);
        assertThat(ledger()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT envelope->>'action' FROM audit_source_event", String.class)).isEqualTo("ACCOUNT_STATUS_CHANGED");
    }

    @Test
    void anInterruptedRunResumesWithoutDuplicatesOrLoss() {
        for (int i = 0; i < 6; i++) {
            adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-05-0" + (i + 1) + " 10:00:00");
        }
        AtomicInteger calls = new AtomicInteger();
        IdentityAuditRecorder crashing = new IdentityAuditRecorder(jdbc, tm, 32768) {
            @Override
            public HistoricalImport.Result recordHistorical(UUID id, Instant at, AuditFact f, boolean dry) {
                if (calls.incrementAndGet() == 4) {
                    throw new IllegalStateException("simulated crash");
                }
                return super.recordHistorical(id, at, f, dry);
            }
        };
        assertThatThrownBy(() -> tool(crashing).run(false)).hasMessageContaining("simulated crash");
        assertThat(ledger()).as("rows committed before the crash stay (each row is its own transaction)").isEqualTo(3);
        var resumed = tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(6);
        assertThat(resumed.get("admin_user_audit", "ALREADY_PRESENT")).isEqualTo(3);
        assertThat(resumed.get("admin_user_audit", "INSERTED")).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT event_id) FROM audit_source_event", Long.class)).isEqualTo(6);
    }

    @Test
    void theLimitStagesTheImportAndTheLegacyTablesAreNeverModified() {
        seedLegacy();
        long adminBefore = jdbc.queryForObject("SELECT count(*) FROM admin_user_audit", Long.class);
        String checksum = jdbc.queryForObject("SELECT md5(string_agg(t::text, '|' ORDER BY id)) FROM admin_user_audit t", String.class);
        var staged = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"), 2, 3, false).run(false);
        assertThat(staged.get("admin_user_audit", "scanned") + staged.get("security_event", "scanned")).isEqualTo(3);
        tool(recorder).run(false);
        assertThat(ledger()).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_user_audit", Long.class)).isEqualTo(adminBefore);
        assertThat(jdbc.queryForObject("SELECT md5(string_agg(t::text, '|' ORDER BY id)) FROM admin_user_audit t", String.class)).isEqualTo(checksum);
    }

    @Test
    void theSourceTimezoneParameterChangesTheInstantAndIsRecordedInTheManifest() {
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-06-01 12:00:00");
        var m = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("Asia/Ho_Chi_Minh"), 10, 0, false).run(false);
        assertThat(jdbc.queryForObject("SELECT envelope->>'occurredAt' FROM audit_source_event", String.class)).isEqualTo("2025-06-01T05:00:00.000Z");
        assertThat(m.toJson()).contains("\"sourceTimezone\":\"Asia/Ho_Chi_Minh\"");
    }

    @Test
    void withoutAVerifiedTimeZoneTheTimestampsAreNeverConvertedOnAGuess() {
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-06-01 12:00:00");
        secRow("ACCOUNT_LOCKOUT", U1, "Automatic failed-password policy", "2025-06-02 12:00:00");
        var m = new IdentityHistoricalBackfill(jdbc, recorder, null, 10, 0, false).run(false);
        assertThat(ledger()).isZero();
        assertThat(m.get("admin_user_audit", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(m.get("security_event", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(m.toJson()).contains("\"sourceTimezone\":\"UNRESOLVED\"").contains("UNRESOLVED_NO_REFERENCE_RECORDS");
    }

    /** A live event that links a legacy row, written now by a writer whose JVM zone is Asia/Ho_Chi_Minh (the legacy row carries that wall time). */
    private long linkedReference(String wall) {
        long linked = adminRow("ROLES", "[USER]", "[ADMIN]", "ACTIVE", "ACTIVE", wall);
        new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordInTransaction(
                AuditFact.of("ROLE_CHANGED", "SUCCESS", new AuditActor("USER", U2.toString(), List.of("ADMIN"), "SERVER_RESOLVED", "JWT"), "USER", U1.toString())
                        .before("roles", "USER").after("roles", "ADMIN").metadata("legacy_source", "admin_user_audit", "legacy_id", linked).build()));
        return linked;
    }

    @Test
    void aReferenceRecordWrittenAfterTheCutoverNeverVerifiesTheHistoricalPeriod() {
        // AUTH-4 finding: the only reference was written by the NEW deployment; it must not turn an unverified past into UTC (or any other zone)
        String wall = java.time.LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        long linked = linkedReference(wall);
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-06-01 12:00:00");
        secRow("ACCOUNT_LOCKOUT", U1, "Automatic failed-password policy", "2025-06-02 12:00:00");
        var m = new IdentityHistoricalBackfill(jdbc, recorder, null, 10, 0, false).run(false);
        assertThat(m.get("admin_user_audit", "ALREADY_PRESENT_LINKED_LIVE")).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(m.get("security_event", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "INSERTED") + m.get("security_event", "INSERTED")).isZero();
        assertThat(m.toJson()).contains("EVIDENCE_LINKED_LIVE_EVENTS_SPAN").contains("\"timezoneEvidencePairs\":1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope->'metadata'->>'historical_import' IS NOT NULL", Long.class)).isZero();
        assertThat(linked).isPositive();
    }

    @Test
    void anOperatorWindowRejectsReferencesOutsideItAndLeavesEveryRowUnresolved() {
        linkedReference(java.time.LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString());
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-06-01 12:00:00");
        var m = new IdentityHistoricalBackfill(jdbc, recorder, null, java.time.LocalDateTime.parse("2025-01-01T00:00:00"), java.time.LocalDateTime.parse("2025-12-31T23:59:59"), 10, 0, false).run(false);
        assertThat(m.toJson()).contains("UNRESOLVED_NO_REFERENCE_RECORDS").contains("\"timezoneEvidencePairs\":0").contains("\"timezoneEvidencePairsRejected\":1");
        assertThat(m.get("admin_user_audit", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "INSERTED")).isZero();
    }

    @Test
    void autoWithAWindowUsesOnlyReferenceRecordsInsideItAndConvertsOnlyTheWindow() {
        // a dual-write reference INSIDE the verified window (UTC+7 writer), historical rows inside and outside it
        linkedReference("2025-06-10T09:00:00");
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-06-01 12:00:00");   // inside
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-08-01 12:00:00");   // outside
        // the reference's live event instant must be the true instant of the wall time (2025-06-10T02:00Z) for the offset to be +07:00
        jdbc.execute("ALTER TABLE audit_source_event DISABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.update("UPDATE audit_source_event SET occurred_at = '2025-06-10T02:00:00Z'");
        jdbc.execute("ALTER TABLE audit_source_event ENABLE TRIGGER trg_audit_source_event_no_update_delete");
        var m = new IdentityHistoricalBackfill(jdbc, recorder, null, java.time.LocalDateTime.parse("2025-06-01T00:00:00"), java.time.LocalDateTime.parse("2025-06-30T23:59:59"), 10, 0, false).run(false);
        assertThat(m.toJson()).contains("\"sourceTimezone\":\"+07:00\"").contains("EVIDENCE_LINKED_LIVE_EVENTS_WINDOW").contains("\"evidenceWindowUntil\":\"2025-06-30T23:59:59\"");
        assertThat(m.get("admin_user_audit", "INSERTED")).isEqualTo(1);
        assertThat(m.get("admin_user_audit", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT envelope->>'occurredAt' FROM audit_source_event WHERE envelope->'metadata'->>'historical_import' IS NOT NULL", String.class))
                .isEqualTo("2025-06-01T05:00:00.000Z");
    }

    @Test
    void anOperatorConfirmedZoneWithAWindowConvertsOnlyInsideTheWindow() {
        seedLegacy();   // admin rows 2025-03-04..07, security rows 2025-04-01..04
        var m = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"), java.time.LocalDateTime.parse("2025-03-01T00:00:00"), java.time.LocalDateTime.parse("2025-03-31T23:59:59"), 10, 0, false).run(false);
        assertThat(m.toJson()).contains("OPERATOR_CONFIRMED_WINDOW").contains("\"evidenceWindowFrom\":\"2025-03-01T00:00\"");
        assertThat(m.get("admin_user_audit", "INSERTED")).isEqualTo(2);
        // both eligible security rows are outside the window: unresolved, never converted
        assertThat(m.get("security_event", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(2);
        assertThat(m.get("security_event", "INSERTED")).isZero();
        assertThat(ledger()).isEqualTo(2);
    }

    @Test
    void windowBoundariesAreInclusiveToTheMicrosecond() {
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-04 05:06:07.123455");   // 1 us before the window
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-04 05:06:07.123456");   // first instant
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-04 05:06:08");          // inside
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-04 05:06:09.000000");   // last instant
        adminRow("STATUS", "[USER]", "[USER]", "ACTIVE", "LOCKED", "2025-03-04 05:06:09.000001");   // 1 us after the window
        var m = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"), java.time.LocalDateTime.parse("2025-03-04T05:06:07.123456"), java.time.LocalDateTime.parse("2025-03-04T05:06:09"), 10, 0, false).run(false);
        assertThat(m.get("admin_user_audit", "INSERTED")).isEqualTo(3);
        assertThat(m.get("admin_user_audit", "excluded:TIMEZONE_UNRESOLVED")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT envelope->>'occurredAt' FROM audit_source_event ORDER BY occurred_at", String.class))
                .containsExactly("2025-03-04T05:06:07.123Z", "2025-03-04T05:06:08.000Z", "2025-03-04T05:06:09.000Z");
    }

    @Test
    void theEvidenceWindowMustBeOrdered() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"),
                        java.time.LocalDateTime.parse("2025-03-05T00:00:00"), java.time.LocalDateTime.parse("2025-03-04T00:00:00"), 10, 0, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(HistoricalBackfillRunner.parseWindow(" ")).isNull();
        assertThat(HistoricalBackfillRunner.parseWindow("2026-12-11T13:01:49.123456")).isEqualTo(java.time.LocalDateTime.of(2026, 12, 11, 13, 1, 49, 123_456_000));
    }

    @Test
    void aDryRunIsReadOnlyBecauseTheDatabaseRefusesEveryWriteAndStillPredictsTheExecution() {
        seedLegacy();
        jdbc.execute("CREATE OR REPLACE FUNCTION qa_refuse_write() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'qa: write refused'; END $$");
        jdbc.execute("CREATE TRIGGER qa_no_write_event BEFORE INSERT ON audit_source_event FOR EACH ROW EXECUTE FUNCTION qa_refuse_write()");
        jdbc.execute("CREATE TRIGGER qa_no_write_state BEFORE INSERT ON audit_delivery_state FOR EACH ROW EXECUTE FUNCTION qa_refuse_write()");
        try {
            long seqBefore = jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class);
            var dry = tool(recorder).run(true);
            assertThat(dry.get("admin_user_audit", "WOULD_INSERT")).isEqualTo(2);
            assertThat(dry.get("security_event", "WOULD_INSERT")).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT last_value FROM audit_source_event_source_seq_seq", Long.class)).isEqualTo(seqBefore);
            // the same database refuses the execution: the trigger really guards the write path the dry-run must never take
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> tool(recorder).run(false)).hasMessageContaining("write refused");
        } finally {
            jdbc.execute("DROP TRIGGER qa_no_write_event ON audit_source_event");
            jdbc.execute("DROP TRIGGER qa_no_write_state ON audit_delivery_state");
            jdbc.execute("DROP FUNCTION qa_refuse_write()");
        }
        assertThat(ledger()).isZero();
    }

    @Test
    void theManifestAndEventIdentityAreIndependentOfBatchSizeAndStableAcrossRuns() {
        seedLegacy();
        var first = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"), 1, 0, false).run(true).toJson();
        var second = new IdentityHistoricalBackfill(jdbc, recorder, ZoneId.of("UTC"), 500, 0, false).run(true).toJson();
        assertThat(sourceDigest(first, "admin_user_audit")).isEqualTo(sourceDigest(second, "admin_user_audit"));
        assertThat(sourceDigest(first, "security_event")).isEqualTo(sourceDigest(second, "security_event"));
        assertThat(first.replace("\"batchSize\":1,", "")).isEqualTo(second.replace("\"batchSize\":500,", ""));
    }

    @Test
    void theLivePathRefusesToStampTheHistoricalMarkerSoOnlyTheImporterCanProduceImportedEvents() {
        var forged = AuditFact.of("ROLE_CHANGED", "SUCCESS", new AuditActor("USER", U2.toString(), List.of("ADMIN"), "SERVER_RESOLVED", "JWT"), "USER", U1.toString())
                .before("roles", "USER").after("roles", "ADMIN")
                .metadata("legacy_source", "admin_user_audit", "legacy_id", 1L, "historical_import", "HISTORICAL_V1").build();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordInTransaction(forged)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ledger()).isZero();
    }

    @Test
    void roleSetParsingAcceptsOnlyTheLegacyFormat() {
        assertThat(IdentityHistoricalBackfill.roleCsv("[USER, ADMIN]")).isEqualTo("ADMIN,USER");
        assertThat(IdentityHistoricalBackfill.roleCsv("[]")).isEmpty();
        assertThat(IdentityHistoricalBackfill.roleCsv("ADMIN")).isNull();
        assertThat(IdentityHistoricalBackfill.roleCsv("[admin; drop]")).isNull();
        assertThat(IdentityHistoricalBackfill.roleCsv(null)).isNull();
    }
}
