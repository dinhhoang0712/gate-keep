package com.ticketing.identity.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * F-ID-01: the real migration directory (classpath:db/migration, with the historical single-underscore V4/V5 files still present and
 * still ignored) against a real PostgreSQL. No repair, no checksum change, no validateMigrationNaming (the historical names would fail it).
 */
class IdentityFlywayMigrationIT {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static final AtomicInteger DB = new AtomicInteger();

    @BeforeAll
    static void start() {
        PG.start();
    }

    @AfterAll
    static void stop() {
        PG.stop();
    }

    private String newDatabase() throws SQLException {
        String name = "identity_" + DB.incrementAndGet();
        try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + name);
        }
        return "jdbc:postgresql://" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + name;
    }

    private Flyway flyway(String url) {
        return Flyway.configure().dataSource(url, PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").validateMigrationNaming(true).load();
    }

    private Connection open(String url) throws SQLException {
        return DriverManager.getConnection(url, PG.getUsername(), PG.getPassword());
    }

    private static List<String> list(Connection c, String sql) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            while (r.next()) {
                out.add(r.getString(1));
            }
        }
        return out;
    }

    private static boolean hasObjects(Connection c) throws SQLException {
        return list(c, "SELECT to_regclass('public.admin_user_audit') IS NOT NULL AND to_regclass('public.security_event') IS NOT NULL").get(0).equals("t")
                && list(c, "SELECT count(*) FROM information_schema.columns WHERE table_name='users' AND column_name='password_throttle_until'").get(0).equals("1");
    }

    private static final java.util.Map<String, Integer> DEV_CHECKSUMS = java.util.Map.of("4", -1956759068, "5", 632350992);

    @Test
    void theOriginallyAppliedFileNamesAreRestoredAndNoInvalidNameRemainsInTheScannedLocation() throws Exception {
        assertThat(Files.exists(Path.of("src/main/resources/db/migration/V4__batch02_identity_integrity.sql"))).isTrue();
        assertThat(Files.exists(Path.of("src/main/resources/db/migration/V5__batch02_security_events.sql"))).isTrue();
        assertThat(Files.exists(Path.of("src/main/resources/db/migration/V4_identity_integrity.sql"))).isFalse();
        assertThat(Files.exists(Path.of("src/main/resources/db/migration/V5_security_events.sql"))).isFalse();
        try (var names = Files.list(Path.of("src/main/resources/db/migration"))) {
            assertThat(names.map(f -> f.getFileName().toString()).toList()).allMatch(n -> n.matches("V\\d+__[A-Za-z0-9_]+\\.sql"));
        }
        var info = flyway(newDatabase()).info().all();
        assertThat(info).extracting(i -> i.getVersion().getVersion()).containsExactly("1", "4", "5", "6", "7", "8");
    }

    @Test
    void restoredV4AndV5CarryTheExactChecksumsRecordedInTheDevelopmentHistory() throws Exception {
        var info = flyway(newDatabase()).info().all();
        for (var i : info) {
            if (DEV_CHECKSUMS.containsKey(i.getVersion().getVersion())) {
                assertThat(i.getChecksum()).as("checksum of V" + i.getVersion()).isEqualTo(DEV_CHECKSUMS.get(i.getVersion().getVersion()));
                assertThat(i.getDescription()).isIn("batch02 identity integrity", "batch02 security events");
            }
        }
    }

    @Test
    void cleanInstallAppliesV1V4V5V6V7AndCreatesTheObjectsTheApplicationNeeds() throws Exception {
        String url = newDatabase();
        MigrateResult result = flyway(url).migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(6);
        flyway(url).validate();
        try (Connection c = open(url)) {
            assertThat(list(c, "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")).containsExactly("1", "4", "5", "6", "7", "8");
            assertThat(list(c, "SELECT count(*) FROM audit_source_event")).containsExactly("0");
            assertThat(list(c, "SELECT count(*) FROM audit_delivery_state")).containsExactly("0");
            assertThat(hasObjects(c)).isTrue();
            try (Statement s = c.createStatement()) { // the exact statements the application issues
                s.execute("INSERT INTO admin_user_audit (actor_email, target_user_id, action, before_role_set, after_role_set, before_status, after_status, created_at) "
                        + "VALUES ('a@example.com', gen_random_uuid(), 'STATUS', '[]', '[]', 'ACTIVE', 'LOCKED', now())");
                s.execute("INSERT INTO security_event (event_type, subject_email, actor_user_id, detail, created_at) VALUES ('ACCOUNT_LOCKOUT', 'a@example.com', gen_random_uuid(), 'x', now())");
                s.execute("SELECT password_throttle_until FROM users");
            }
        }
    }

    @Test
    void anExistingDatabaseThatOnlyEverRanV1IsUpgradedWithoutLosingData() throws Exception {
        String url2 = newDatabase();
        MigrateResult v1 = Flyway.configure().dataSource(url2, PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").validateMigrationNaming(true).target("1").load().migrate();
        assertThat(v1.migrationsExecuted).isEqualTo(1);
        UUID user = UUID.randomUUID();
        String checksumBefore;
        try (Connection c = open(url2); Statement s = c.createStatement()) {
            s.execute("INSERT INTO users (id, email, password_hash, full_name) VALUES ('" + user + "', 'keep@example.com', 'hash', 'Keep Me')");
            assertThat(hasObjects(c)).isFalse();
            checksumBefore = list(c, "SELECT checksum FROM flyway_schema_history WHERE version = '1'").get(0);
        }
        MigrateResult upgrade = flyway(url2).migrate();
        assertThat(upgrade.success).isTrue();
        assertThat(upgrade.migrationsExecuted).isEqualTo(5);
        flyway(url2).validate();
        try (Connection c = open(url2)) {
            assertThat(hasObjects(c)).isTrue();
            assertThat(list(c, "SELECT email FROM users WHERE id = '" + user + "'")).containsExactly("keep@example.com");
            assertThat(list(c, "SELECT checksum FROM flyway_schema_history WHERE version = '1'").get(0)).isEqualTo(checksumBefore);
        }
    }

    @Test
    void aDatabaseWhoseObjectsWereCreatedByHandWithoutHistoryFailsLoudlyAtV4AndIsLeftUnchanged() throws Exception {
        // Not a supported state any more (V4/V5 are real migrations again); the point is that it fails loudly instead of being silently accepted.
        String url = newDatabase();
        Flyway.configure().dataSource(url, PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").target("1").load().migrate();
        try (Connection c = open(url); Statement s = c.createStatement()) {
            s.execute("ALTER TABLE users ADD COLUMN password_throttle_until TIMESTAMP");
        }
        assertThatThrownBy(() -> flyway(url).migrate()).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
        try (Connection c = open(url)) {
            assertThat(list(c, "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")).containsExactly("1");
            assertThat(list(c, "SELECT to_regclass('public.audit_source_event')::text")).containsNull();
        }
    }

    @Test
    void migrateIsIdempotentAndValidationStaysClean() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();
        assertThat(flyway(url).migrate().migrationsExecuted).isZero();
        flyway(url).validate();
        flyway(url).validate();
        assertThat(flyway(url).info().all()).allMatch(i -> i.getState() == MigrationState.SUCCESS);
    }
}
