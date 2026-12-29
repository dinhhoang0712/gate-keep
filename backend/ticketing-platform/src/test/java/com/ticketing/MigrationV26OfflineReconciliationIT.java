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
 * V26 (BATCH-08 Phase 05, reconciliation status + close candidate) on an isolated PostgreSQL: a POPULATED V25 database (authorities in several states,
 * snapshots, deny lists, sync batches, observations linked to check-in records) upgrades to V26 with no data loss, unchanged identities and
 * relationships, correct defaults, Flyway validation, and the new invariants enforced. Never touches a shared Development database.
 */
class MigrationV26OfflineReconciliationIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() { pg.start(); }

    @AfterAll
    static void stop() { pg.stop(); }

    private String newDb() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) { s.execute("CREATE DATABASE " + db); }
        return db;
    }

    private String url(String db) { return pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1"); }

    private Flyway flyway(String db, String target) {
        var cfg = Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration");
        if (target != null) cfg.target(target);
        return cfg.load();
    }

    private void exec(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) { s.execute(sql); }
    }

    private String scalar(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    /** Fingerprint of every pre-V26 column of the offline tables and of the check-in records (the columns V26 adds are deliberately excluded). */
    private String fingerprint(String db) throws SQLException {
        return String.join("|",
                scalar(db, "SELECT md5(string_agg(concat_ws(',', id, designation_id, event_id, device_id, authority_epoch, state, resolution, granted_by, activated_at, state_changed_at, last_contact_at, lease_not_after, closed_at, closed_by, closure_evidence_kind, closure_evidence_ref), ';' ORDER BY id)) FROM offline_designations"),
                scalar(db, "SELECT md5(string_agg(concat_ws(',', snapshot_id, designation_id, version, event_id, denied_count, deny_digest), ';' ORDER BY id)) FROM offline_snapshots"),
                scalar(db, "SELECT md5(string_agg(concat_ws(',', snapshot_id, ticket_id, reason), ';' ORDER BY snapshot_id, ticket_id)) FROM offline_snapshot_denied"),
                scalar(db, "SELECT md5(string_agg(concat_ws(',', batch_id, designation_id, device_id, items_digest, item_count, closing, first_received_at), ';' ORDER BY batch_id)) FROM offline_sync_batches"),
                scalar(db, "SELECT md5(string_agg(concat_ws(',', id, idempotency_key, designation_id, device_id, event_id, authority_epoch, offline_seq, kind, local_decision, local_reason, request_fingerprint, ticket_id, client_checkin_at, server_received_at, batch_id, authoritative_outcome, checkin_record_id), ';' ORDER BY id)) FROM offline_observations"),
                scalar(db, "SELECT md5(string_agg(r::text, ';' ORDER BY id)) FROM checkin_records r"),
                scalar(db, "SELECT md5(string_agg(d::text, ';' ORDER BY id)) FROM checkin_devices d"));
    }

    @Test
    void aPopulatedV25DatabaseUpgradesToV26WithoutLosingOrRelinkingAnything() throws Exception {
        String db = newDb();
        flyway(db, "25").migrate();
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID(), d1 = UUID.randomUUID(), d2 = UUID.randomUUID(), t1 = UUID.randomUUID(), t2 = UUID.randomUUID(), t3 = UUID.randomUUID();
        UUID des1 = UUID.randomUUID(), des2 = UUID.randomUUID(), snap = UUID.randomUUID(), b1 = UUID.randomUUID(), b2 = UUID.randomUUID(), k1 = UUID.randomUUID(), k2 = UUID.randomUUID(), k3 = UUID.randomUUID();
        for (UUID[] dv : new UUID[][]{{d1, e1}, {d2, e2}}) exec(db, "INSERT INTO checkin_devices(device_id,label,event_id,status,api_key_hash) VALUES ('%s','gate','%s','ACTIVE','h-%s')".formatted(dv[0], dv[1], dv[0]));
        exec(db, "INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,server_received_at,outcome,entry_no) VALUES ('%s','%s','%s','%s', now(), 'ACCEPTED', 1)".formatted(t1, e1, d1, k1));
        exec(db, "INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,server_received_at,outcome,entry_no) VALUES ('%s','%s','%s','%s', now(), 'ACCEPTED', 1)".formatted(t3, e2, d2, k3));
        // event 1: an ACTIVE authority with a snapshot, deny list, two batches and observations (one linked to its record)
        exec(db, "INSERT INTO offline_designations(designation_id,event_id,device_id,authority_epoch,state,granted_by,granted_at,activated_at,state_changed_at,last_contact_at,lease_not_after) VALUES ('%s','%s','%s',1,'ACTIVE','admin',now(),now(),now(),now(), now() + interval '10 minutes')".formatted(des1, e1, d1));
        exec(db, "INSERT INTO offline_snapshots(snapshot_id,designation_id,version,event_id,created_at,denied_count,deny_digest) VALUES ('%s','%s',1,'%s',now(),1,'%s')".formatted(snap, des1, e1, "a".repeat(64)));
        exec(db, "INSERT INTO offline_snapshot_denied(snapshot_id,ticket_id,reason) VALUES ('%s','%s','VOID')".formatted(snap, t2));
        exec(db, "INSERT INTO offline_sync_batches(batch_id,designation_id,device_id,items_digest,item_count,closing,first_received_at) VALUES ('%s','%s','%s','%s',2,false,now())".formatted(b1, des1, d1, "b".repeat(64)));
        exec(db, "INSERT INTO offline_sync_batches(batch_id,designation_id,device_id,items_digest,item_count,closing,first_received_at) VALUES ('%s','%s','%s','%s',1,true,now())".formatted(b2, des1, d1, "c".repeat(64)));
        exec(db, ("INSERT INTO offline_observations(idempotency_key,designation_id,device_id,event_id,authority_epoch,offline_seq,kind,local_decision,request_fingerprint,ticket_id,client_checkin_at,server_received_at,batch_id,authoritative_outcome,checkin_record_id) "
                + "VALUES ('%s','%s','%s','%s',1,1,'ADMISSION','PROVISIONAL_ADMIT','fp1','%s',now(),now(),'%s','ACCEPTED',(SELECT id FROM checkin_records WHERE idempotency_key='%s'))").formatted(k1, des1, d1, e1, t1, b1, k1));
        exec(db, ("INSERT INTO offline_observations(idempotency_key,designation_id,device_id,event_id,authority_epoch,offline_seq,kind,local_decision,request_fingerprint,ticket_id,client_checkin_at,server_received_at,batch_id,authoritative_outcome) "
                + "VALUES ('%s','%s','%s','%s',1,2,'OBSERVATION','PROVISIONAL_DENY','fp2','%s',now(),now(),'%s','RECORDED')").formatted(k2, des1, d1, e1, t2, b2));
        // event 2: a CLOSED (reconciled) authority with its own linked observation
        UUID b3 = UUID.randomUUID();
        exec(db, "INSERT INTO offline_designations(designation_id,event_id,device_id,authority_epoch,state,resolution,granted_by,granted_at,activated_at,state_changed_at,closed_at,closed_by,closure_evidence_kind,closure_evidence_ref) VALUES ('%s','%s','%s',1,'CLOSED','RECONCILED','admin',now(),now(),now(),now(),'admin','E1','closing sync')".formatted(des2, e2, d2));
        exec(db, "INSERT INTO offline_sync_batches(batch_id,designation_id,device_id,items_digest,item_count,closing,first_received_at) VALUES ('%s','%s','%s','%s',1,true,now())".formatted(b3, des2, d2, "d".repeat(64)));
        exec(db, ("INSERT INTO offline_observations(idempotency_key,designation_id,device_id,event_id,authority_epoch,offline_seq,kind,local_decision,request_fingerprint,ticket_id,client_checkin_at,server_received_at,batch_id,authoritative_outcome,checkin_record_id) "
                + "VALUES ('%s','%s','%s','%s',1,1,'ADMISSION','PROVISIONAL_ADMIT','fp3','%s',now(),now(),'%s','ACCEPTED',(SELECT id FROM checkin_records WHERE idempotency_key='%s'))").formatted(k3, des2, d2, e2, t3, b3, k3));

        String before = fingerprint(db);
        long observations = Long.parseLong(scalar(db, "SELECT count(*) FROM offline_observations"));

        flyway(db, null).migrate();
        flyway(db, null).validate();

        assertThat(scalar(db, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(scalar(db, "SELECT max(version::int)::text FROM flyway_schema_history"));
        assertThat(scalar(db, "SELECT count(*) FROM flyway_schema_history WHERE version = '26' AND success")).isEqualTo("1");
        assertThat(fingerprint(db)).as("every pre-V26 column of authorities, snapshots, deny lists, batches, observations, records and devices is byte-identical").isEqualTo(before);
        assertThat(Long.parseLong(scalar(db, "SELECT count(*) FROM offline_observations"))).isEqualTo(observations);
        // new columns: neutral defaults, nothing is reclassified by the migration
        assertThat(scalar(db, "SELECT count(*) FROM offline_observations WHERE reconciliation_status <> 'NONE' OR recovered_by IS NOT NULL")).isEqualTo("0");
        assertThat(scalar(db, "SELECT count(*) FROM offline_sync_batches WHERE close_candidate")).isEqualTo("0");
        // relationships and invariants still hold
        assertThat(scalar(db, "SELECT count(*) FROM offline_observations o JOIN checkin_records c ON c.id = o.checkin_record_id WHERE c.device_id = o.device_id AND c.event_id = o.event_id AND c.idempotency_key = o.idempotency_key")).isEqualTo("2");
        assertThat(scalar(db, "SELECT count(*) FROM offline_observations o LEFT JOIN offline_sync_batches b USING (batch_id) WHERE b.batch_id IS NULL")).isEqualTo("0");
        assertThat(scalar(db, "SELECT count(*) FROM (SELECT ticket_id FROM checkin_records WHERE outcome='ACCEPTED' GROUP BY ticket_id HAVING count(*) > 1) x")).isEqualTo("0");
        assertThat(scalar(db, "SELECT state || '/' || resolution FROM offline_designations WHERE designation_id = '%s'".formatted(des2))).isEqualTo("CLOSED/RECONCILED");
        assertThat(scalar(db, "SELECT state FROM offline_designations WHERE designation_id = '%s'".formatted(des1))).isEqualTo("ACTIVE");
        // the new invariants are enforced on top of the upgraded data
        assertThatThrownBy(() -> exec(db, "UPDATE offline_observations SET reconciliation_status = 'RECOVERED_FOR_REVIEW' WHERE idempotency_key = '%s'".formatted(k2))).hasMessageContaining("chk_offline_observation_recovered");
        assertThatThrownBy(() -> exec(db, "UPDATE offline_observations SET reconciliation_status = 'BOGUS' WHERE idempotency_key = '%s'".formatted(k2))).hasMessageContaining("chk_offline_observation_recon");
        exec(db, "UPDATE offline_observations SET reconciliation_status = 'RECOVERED_FOR_REVIEW', recovered_by = 'admin' WHERE idempotency_key = '%s'".formatted(k2));
    }
}
