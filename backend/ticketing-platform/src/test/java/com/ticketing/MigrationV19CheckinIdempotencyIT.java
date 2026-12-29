package com.ticketing;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V19 (BATCH-07, D-B07-04) on an isolated PostgreSQL database: V18 -> V19 keeps every historical row byte-for-byte, leaves
 * request_fingerprint NULL for them, keeps cross-device uniqueness for authenticated outcomes, and lets pre-authentication
 * rejections coexist with a later valid use of the same identifier.
 */
class MigrationV19CheckinIdempotencyIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String freshDatabaseAtV18() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "18").migrate();
        return db;
    }

    private Flyway flyway(String db, String target) {
        return Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target(target).load();
    }

    private String url(String db) {
        return pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
    }

    private void exec(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private String scalar(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void record(String db, UUID key, UUID ticket, String outcome) throws SQLException {
        exec(db, "INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,server_received_at,outcome,entry_no) VALUES ('%s','%s',NULL,'%s', now(), '%s', %s)"
                .formatted(ticket, UUID.randomUUID(), key, outcome, "ACCEPTED".equals(outcome) ? "1" : "NULL"));
    }

    @Test
    void v18ToV19KeepsHistoryAndScopesTheIdentifierUniqueness() throws Exception {
        String db = freshDatabaseAtV18();
        UUID k1 = UUID.randomUUID(), k2 = UUID.randomUUID(), k3 = UUID.randomUUID();
        record(db, k1, UUID.randomUUID(), "ACCEPTED");
        record(db, k2, UUID.randomUUID(), "DUPLICATE");
        record(db, k3, UUID.randomUUID(), "TICKET_VOIDED");
        String before = scalar(db, "SELECT md5(string_agg(id||'|'||idempotency_key||'|'||outcome||'|'||coalesce(entry_no::text,''), ',' ORDER BY id)) FROM checkin_records");

        flyway(db, "19").migrate();

        assertThat(scalar(db, "SELECT md5(string_agg(id||'|'||idempotency_key||'|'||outcome||'|'||coalesce(entry_no::text,''), ',' ORDER BY id)) FROM checkin_records")).isEqualTo(before);
        assertThat(scalar(db, "SELECT count(*) FROM checkin_records WHERE request_fingerprint IS NOT NULL")).isEqualTo("0");
        assertThat(scalar(db, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo("19");

        // authenticated outcomes: still globally unique (cross-device reuse stays detectable)
        assertThatThrownBy(() -> record(db, k2, UUID.randomUUID(), "DUPLICATE")).hasMessageContaining("idx_checkin_records_key_authenticated");
        // pre-authentication rejections never occupy the identifier
        UUID k4 = UUID.randomUUID();
        record(db, k4, UUID.randomUUID(), "DEVICE_NOT_FOUND");
        record(db, k4, UUID.randomUUID(), "DEVICE_REVOKED");
        record(db, k4, UUID.randomUUID(), "ACCEPTED");
        assertThat(scalar(db, "SELECT count(*) FROM checkin_records WHERE idempotency_key = '" + k4 + "'")).isEqualTo("3");
        assertThatThrownBy(() -> record(db, k4, UUID.randomUUID(), "DUPLICATE")).isInstanceOf(SQLException.class);
        // the one-ACCEPTED-per-ticket guard from V4 is untouched
        UUID t = UUID.randomUUID();
        record(db, UUID.randomUUID(), t, "ACCEPTED");
        assertThatThrownBy(() -> record(db, UUID.randomUUID(), t, "ACCEPTED")).isInstanceOf(SQLException.class);
    }
}
