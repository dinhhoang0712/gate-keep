package com.ticketing;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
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
 * V24 (BATCH-08, offline authority) on an isolated PostgreSQL: V23 -> V24 keeps existing business rows byte-for-byte, a fresh install
 * migrates and validates, the schema invariants hold, and a failed V24 leaves nothing behind and can be re-run.
 */
class MigrationV24OfflineAuthorityIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() { pg.start(); }

    @AfterAll
    static void stop() { pg.stop(); }

    private String newDb() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        return db;
    }

    private Flyway flyway(String db, String target) {
        var cfg = Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration");
        if (target != null) cfg.target(target);
        return cfg.load();
    }

    private String url(String db) { return pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1"); }

    private void exec(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) { s.execute(sql); }
    }

    private String scalar(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    @Test
    void v23ToV24KeepsExistingRowsAndFreshInstallValidates() throws Exception {
        String db = newDb();
        flyway(db, "23").migrate();
        UUID event = UUID.randomUUID(), device = UUID.randomUUID();
        exec(db, "INSERT INTO checkin_devices(device_id,label,event_id,status,api_key_hash) VALUES ('%s','gate','%s','ACTIVE','h-%s')".formatted(device, event, device));
        exec(db, "INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,server_received_at,outcome,entry_no) VALUES ('%s','%s','%s','%s', now(), 'ACCEPTED', 1)"
                .formatted(UUID.randomUUID(), event, device, UUID.randomUUID()));
        String before = scalar(db, "SELECT md5(string_agg(d::text, ',' ORDER BY id)) FROM checkin_devices d") + "|"
                + scalar(db, "SELECT md5(string_agg(r::text, ',' ORDER BY id)) FROM checkin_records r");
        flyway(db, null).migrate();
        flyway(db, null).validate();
        String after = scalar(db, "SELECT md5(string_agg(d::text, ',' ORDER BY id)) FROM checkin_devices d") + "|"
                + scalar(db, "SELECT md5(string_agg(r::text, ',' ORDER BY id)) FROM checkin_records r");
        assertThat(after).as("existing business data untouched").isEqualTo(before);
        assertThat(scalar(db, "SELECT count(*) FROM information_schema.tables WHERE table_name IN ('offline_designations','offline_snapshots','offline_snapshot_denied')")).isEqualTo("3");
        // invariants
        exec(db, "INSERT INTO offline_designations(event_id,device_id,authority_epoch,state,granted_by,granted_at,state_changed_at) VALUES ('%s','%s',1,'GRANTED','a',now(),now())".formatted(event, device));
        assertThatThrownBy(() -> exec(db, "INSERT INTO offline_designations(event_id,device_id,authority_epoch,state,granted_by,granted_at,state_changed_at) VALUES ('%s','%s',2,'GRANTED','a',now(),now())".formatted(event, device)))
                .hasMessageContaining("uq_offline_designation_open");
        assertThatThrownBy(() -> exec(db, "UPDATE offline_designations SET state='CLOSED', closed_at=now()")).hasMessageContaining("chk_offline_designation_resolution");
        exec(db, "UPDATE offline_designations SET state='CLOSED', resolution='RECONCILED', closure_evidence_kind='E1', closure_evidence_ref='r', closed_at=now()");
        exec(db, "INSERT INTO offline_designations(event_id,device_id,authority_epoch,state,granted_by,granted_at,state_changed_at) VALUES ('%s','%s',2,'GRANTED','a',now(),now())".formatted(event, device));
        assertThatThrownBy(() -> exec(db, "INSERT INTO offline_designations(event_id,device_id,authority_epoch,state,resolution,closure_evidence_kind,closure_evidence_ref,closed_at,granted_by,granted_at,state_changed_at) VALUES ('%s','%s',2,'CLOSED','RECONCILED','E1','r',now(),'a',now(),now())".formatted(event, device)))
                .as("epoch unique per event").hasMessageContaining("duplicate key");
    }

    @Test
    void aFailedV24LeavesNothingBehindAndCanBeRerun() throws Exception {
        String db = newDb();
        flyway(db, "23").migrate();
        exec(db, "CREATE TABLE offline_snapshot_denied (x int)"); // conflicting object created last by V24
        assertThatThrownBy(() -> flyway(db, "24").migrate()).isInstanceOf(FlywayException.class);
        assertThat(scalar(db, "SELECT count(*) FROM information_schema.tables WHERE table_name IN ('offline_designations','offline_snapshots')")).as("transactional DDL: no partial V24").isEqualTo("0");
        assertThat(scalar(db, "SELECT count(*) FROM flyway_schema_history WHERE version = '24' AND success")).isEqualTo("0");
        exec(db, "DROP TABLE offline_snapshot_denied");
        flyway(db, null).repair();
        flyway(db, null).migrate();
        assertThat(scalar(db, "SELECT count(*) FROM flyway_schema_history WHERE version = '24' AND success")).isEqualTo("1");
    }
}
