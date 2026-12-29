package com.ticketing.identity.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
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
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * (WP12-04 closure) The original V4/V5 file names are restored in the repository, so the real classpath migrations now line up with the shared
 * Development history. Reproduces, on a disposable database, the Flyway history that the shared Development identity database actually has
 * (read-only inspection, 2026-12-16): versions 1,4,5 applied from V4__batch02_identity_integrity.sql / V5__batch02_security_events.sql
 * whose checksums equal the checksums of the repository's V4_identity_integrity.sql / V5_security_events.sql.
 * The earlier blocker (the files had single-underscore names, so Flyway ignored them and the Dev history showed them as unresolved) is resolved by restoring the original names with byte-identical content.
 */
class IdentityDevHistoryCompatibilityIT {
    private static final Path MIG = Path.of("src/main/resources/db/migration");
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        PG.start();
    }

    @AfterAll
    static void stop() {
        PG.stop();
    }

    private static List<String> list(Connection c, String sql) throws Exception {
        List<String> out = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            while (r.next()) {
                out.add(r.getString(1));
            }
        }
        return out;
    }

    /** Builds a Development-equivalent history by running the REAL repository migrations V1, V4, V5 (the state recorded in the Dev flyway_schema_history). */
    private Flyway real(String url, String target) {
        return Flyway.configure().dataSource(url, PG.getUsername(), PG.getPassword()).locations("classpath:db/migration", "classpath:db/dev-seed").validateMigrationNaming(true).target(target).load();
    }

    private static String checksumOf(Connection c, String version) throws Exception {
        return list(c, "SELECT checksum FROM flyway_schema_history WHERE version='" + version + "'").get(0);
    }

    private static String shape(Connection c) throws Exception {
        return String.join("|", list(c, "SELECT table_name||'.'||column_name||':'||data_type||':'||is_nullable FROM information_schema.columns WHERE table_schema='public' "
                + "AND table_name IN ('users','admin_user_audit','security_event') ORDER BY table_name, column_name"))
                + "#" + String.join("|", list(c, "SELECT indexname||'='||indexdef FROM pg_indexes WHERE schemaname='public' AND tablename IN ('users','admin_user_audit','security_event') ORDER BY indexname"));
    }

    private String url(String db) throws Exception {
        try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        return "jdbc:postgresql://" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + db;
    }

    private Flyway flyway(String url, String... locations) {
        return Flyway.configure().dataSource(url, PG.getUsername(), PG.getPassword()).locations(locations).load();
    }

    @Test
    void developmentEquivalentHistoryIsReproducedByTheRealRepositoryFilesWithTheRecordedChecksums() throws Exception {
        String url = url("dev_history_1");
        real(url, "5").migrate();
        try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
            assertThat(list(c, "SELECT version||' '||description FROM flyway_schema_history ORDER BY installed_rank"))
                    .containsExactly("1 init", "2 seed admin", "3 rename demo admin", "4 batch02 identity integrity", "5 batch02 security events");
            assertThat(checksumOf(c, "4")).isEqualTo("-1956759068");
            assertThat(checksumOf(c, "5")).isEqualTo("632350992");
        }
    }

    @Test
    void v6IsANoOpAndV7AddsTheLedgerOnADevelopmentEquivalentHistoryAndRepeatedValidationStaysClean() throws Exception {
        String url = url("dev_history_2");
        real(url, "5").migrate();
        String shapeBefore;
        try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            s.execute("INSERT INTO users (id, email, password_hash, full_name) VALUES (gen_random_uuid(), 'dev@example.com', 'h', 'Dev')");
            s.execute("INSERT INTO security_event (event_type, subject_email) VALUES ('ACCOUNT_LOCKOUT', 'old@example.com')");
            shapeBefore = shape(c);
        }
        var result = real(url, "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).as("V6 (no-op on this history), V7 (new ledger) and V8 (runtime privileges, no-op without the role)").isEqualTo(3);
        try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
            assertThat(list(c, "SELECT version FROM flyway_schema_history ORDER BY installed_rank")).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
            assertThat(checksumOf(c, "4")).isEqualTo("-1956759068");
            assertThat(checksumOf(c, "5")).isEqualTo("632350992");
            assertThat(shape(c)).as("V6 changed nothing about the V4/V5 objects").isEqualTo(shapeBefore);
            assertThat(list(c, "SELECT email FROM users WHERE email = 'dev@example.com'")).containsExactly("dev@example.com");
            assertThat(list(c, "SELECT subject_email FROM security_event")).containsExactly("old@example.com");
            assertThat(list(c, "SELECT count(*) FROM audit_source_event")).containsExactly("0");
        }
        for (int i = 0; i < 3; i++) {
            real(url, "latest").validate();
        }
        assertThat(real(url, "latest").migrate().migrationsExecuted).isZero();
    }

    @Test
    void v6StillFailsLoudlyWhenAnExistingTableHasADivergentShape() throws Exception {
        String url = url("dev_history_3");
        real(url, "5").migrate();
        try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            s.execute("ALTER TABLE security_event DROP COLUMN detail");
        }
        assertThatThrownBy(() -> real(url, "latest").migrate()).hasMessageContaining("security_event exists but lacks columns");
        try (Connection c = DriverManager.getConnection(url, PG.getUsername(), PG.getPassword())) {
            assertThat(list(c, "SELECT to_regclass('public.audit_source_event')::text")).containsNull();
        }
    }

    @Test
    void anOldHistoryWithTheInvalidNamesCannotBeReintroducedBecauseNamingIsValidated() throws Exception {
        var dir = Files.createTempDirectory("bad-names");
        Files.copy(MIG.resolve("V1__init.sql"), dir.resolve("V1__init.sql"));
        Files.writeString(dir.resolve("V4_identity_integrity.sql"), "SELECT 1;");
        Flyway strict = Flyway.configure().dataSource(url("dev_history_4"), PG.getUsername(), PG.getPassword()).locations("filesystem:" + dir).validateMigrationNaming(true).load();
        assertThatThrownBy(strict::migrate).isInstanceOf(org.flywaydb.core.api.FlywayException.class).hasMessageContaining("V4_identity_integrity.sql");
    }
}
