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

/** V22 (WP12-05A) on an isolated PostgreSQL: V21 -> V22 is additive, keeps legacy evidence untouched and enforces ledger immutability. */
class MigrationV22AuditSourceLedgerIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String url(String db) {
        return pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
    }

    private Flyway flyway(String db, String target) {
        return Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target(target).load();
    }

    private String freshDatabaseAtV21() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "21").migrate();
        return db;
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

    private static final String FP = "a".repeat(64);

    private void ledgerRow(String db, UUID id) throws SQLException {
        exec(db, "INSERT INTO audit_source_event(event_id,schema_version,fingerprint,envelope,occurred_at) VALUES ('%s','1.0','%s','{\"k\":1}', now())".formatted(id, FP));
    }

    @Test
    void v21ToV22IsAdditiveAndLeavesLegacyEvidenceUntouched() throws Exception {
        String db = freshDatabaseAtV21();
        exec(db, "INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,server_received_at,outcome,entry_no) VALUES ('%s','%s',NULL,'%s', now(), 'ACCEPTED', 1)"
                .formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        String before = scalar(db, "SELECT md5(string_agg(id||'|'||idempotency_key||'|'||outcome, ',' ORDER BY id)) FROM checkin_records");
        flyway(db, "22").migrate();
        assertThat(scalar(db, "SELECT md5(string_agg(id||'|'||idempotency_key||'|'||outcome, ',' ORDER BY id)) FROM checkin_records")).isEqualTo(before);
        assertThat(scalar(db, "SELECT count(*) FROM information_schema.tables WHERE table_name IN ('audit_source_event','audit_delivery_state')")).isEqualTo("2");
        assertThat(scalar(db, "SELECT count(*) FROM audit_source_event")).isEqualTo("0");
    }

    @Test
    void ledgerRowsAreImmutableAndDeliveryStateIsConstrained() throws Exception {
        String db = freshDatabaseAtV21();
        flyway(db, "22").migrate();
        UUID id = UUID.randomUUID();
        ledgerRow(db, id);
        assertThatThrownBy(() -> ledgerRow(db, id)).hasMessageContaining("duplicate key");
        assertThatThrownBy(() -> exec(db, "UPDATE audit_source_event SET schema_version='2.0'")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> exec(db, "DELETE FROM audit_source_event")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> exec(db, "TRUNCATE audit_source_event")).hasMessageContaining("truncate"); // FK guard or append-only trigger: either way refused;
        assertThatThrownBy(() -> exec(db, "INSERT INTO audit_source_event(event_id,schema_version,fingerprint,envelope,occurred_at) VALUES ('%s','1.0','bad','{}', now())".formatted(UUID.randomUUID())))
                .hasMessageContaining("fingerprint");
        exec(db, "INSERT INTO audit_delivery_state(event_id) VALUES ('%s')".formatted(id));
        assertThatThrownBy(() -> exec(db, "UPDATE audit_delivery_state SET status='CLAIMED'")).hasMessageContaining("chk_audit_delivery_claim_shape");
        assertThatThrownBy(() -> exec(db, "UPDATE audit_delivery_state SET status='PUBLISHED'")).hasMessageContaining("chk_audit_delivery_published");
        assertThatThrownBy(() -> exec(db, "INSERT INTO audit_delivery_state(event_id) VALUES ('%s')".formatted(UUID.randomUUID()))).hasMessageContaining("foreign key");
        exec(db, "UPDATE audit_delivery_state SET status='PUBLISHED', published_at=now()");
    }
}
