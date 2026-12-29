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
 * V18 (ticket lineage integrity) on isolated PostgreSQL databases, never the main database. TC-DB-LIN-01..06,
 * TC-MIG-V18-*: V17 -> V18 with preserved rows and backfill, every DB-enforceable lineage invariant (and the trigger for the
 * cross-row ones), and guard-and-fail with no V18 history row on every incompatible legacy shape.
 */
class MigrationV18LineageIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String freshDatabaseAtV17() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "17").migrate();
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

    private long count(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private UUID[] eventAndType(String db) throws SQLException {
        UUID e = UUID.randomUUID(), t = UUID.randomUUID();
        exec(db, "INSERT INTO events(event_id,name,venue,starts_at,ends_at,status,created_at,organizer_id,category) VALUES "
                + "('" + e + "','E','V', now()+interval '10 day', now()+interval '11 day', 'PUBLISHED', now(), 'o@x.com', 'MUSIC')");
        exec(db, ("INSERT INTO ticket_types(ticket_type_id,event_id,name,price_cents,quota,issued_count,reserved_count,valid_from,valid_until,created_at,max_entries,bundle_size) "
                + "VALUES ('%s','%s','T',1000,10,0,0,now(),now()+interval '5 day',now(),1,1)").formatted(t, e));
        return new UUID[]{e, t};
    }

    private void ticket(String db, UUID e, UUID t, UUID id, UUID reservation, String status, String source, UUID from, int count, UUID root) throws SQLException {
        exec(db, ("INSERT INTO tickets(ticket_id,ticket_type_id,event_id,status,reservation_id,valid_from,valid_until,created_at,price_cents,owner_email,source,transferred_from,transfer_count%s) "
                + "VALUES ('%s','%s','%s','%s',%s, now(), now()+interval '5 day', now(), 100, 'o@x.com','%s',%s,%d%s)")
                .formatted(root == null ? "" : ",root_ticket_id", id, t, e, status, reservation == null ? "NULL" : "'" + reservation + "'", source,
                        from == null ? "NULL" : "'" + from + "'", count, root == null ? "" : ",'" + root + "'"));
    }

    private void assertPreflightFails(String db, String part) throws SQLException {
        long tickets = count(db, "SELECT count(*) FROM tickets");
        assertThatThrownBy(() -> flyway(db, "18").migrate()).isInstanceOf(FlywayException.class).hasMessageContaining(part);
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='18' AND success")).isZero();
        assertThat(count(db, "SELECT count(*) FROM information_schema.columns WHERE table_name='tickets' AND column_name='root_ticket_id'")).isZero();
        assertThat(count(db, "SELECT count(*) FROM tickets")).isEqualTo(tickets);
    }

    @Test
    void migratesV17ToV18PreservingEveryRowAndBackfillingRoots() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        // a legitimate legacy chain a -> b -> c plus a plain ticket and a guest ticket
        ticket(db, et[0], et[1], a, res, "TRANSFERRED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], b, res, "TRANSFERRED", "TRANSFER", a, 1, null);
        ticket(db, et[0], et[1], c, res, "ISSUED", "TRANSFER", b, 2, null);
        UUID plain = UUID.randomUUID(), guest = UUID.randomUUID();
        ticket(db, et[0], et[1], plain, UUID.randomUUID(), "ISSUED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], guest, null, "ISSUED", "GUEST", null, 0, null);
        long before = count(db, "SELECT count(*) FROM tickets");
        String fingerprint = fingerprint(db);

        flyway(db, "18").migrate();

        assertThat(count(db, "SELECT count(*) FROM tickets")).isEqualTo(before);
        assertThat(count(db, "SELECT count(*) FROM tickets WHERE ticket_id IN ('" + a + "','" + plain + "','" + guest + "') AND root_ticket_id = ticket_id")).isEqualTo(3);
        assertThat(count(db, "SELECT count(*) FROM tickets WHERE ticket_id IN ('" + b + "','" + c + "') AND root_ticket_id = '" + a + "'")).isEqualTo(2);
        assertThat(fingerprint(db)).isEqualTo(fingerprint); // nothing but the new column changed
        flyway(db, "18").validate();
    }

    private String fingerprint(String db) throws SQLException {
        try (Connection cn = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword()); Statement s = cn.createStatement();
             var rs = s.executeQuery("SELECT md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,source,price_cents),'|' ORDER BY ticket_id)) FROM tickets")) {
            rs.next();
            return rs.getString(1);
        }
    }

    @Test
    void preflightStopsOnDuplicateSuccessorsAndNothingIsApplied() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "TRANSFERRED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], UUID.randomUUID(), res, "TRANSFERRED", "TRANSFER", a, 1, null);
        ticket(db, et[0], et[1], UUID.randomUUID(), res, "ISSUED", "TRANSFER", a, 1, null);
        assertPreflightFails(db, "more than one replacement");
    }

    @Test
    void preflightStopsOnAMissingParent() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        ticket(db, et[0], et[1], UUID.randomUUID(), UUID.randomUUID(), "ISSUED", "TRANSFER", UUID.randomUUID(), 1, null);
        assertPreflightFails(db, "missing parent");
    }

    @Test
    void preflightStopsOnATransferCountOutsideZeroToTwo() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        UUID a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, UUID.randomUUID(), "TRANSFERRED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], UUID.randomUUID(), UUID.randomUUID(), "ISSUED", "TRANSFER", a, 7, null);
        assertPreflightFails(db, "transfer_count outside 0..2");
    }

    @Test
    void preflightStopsOnASelfReference() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        UUID a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, UUID.randomUUID(), "ISSUED", "TRANSFER", a, 1, null);
        assertPreflightFails(db, "self reference");
    }

    @Test
    void preflightStopsWhenAReplacementDisagreesWithItsParent() throws Exception {
        String db = freshDatabaseAtV17();
        var et = eventAndType(db);
        UUID a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, UUID.randomUUID(), "TRANSFERRED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], UUID.randomUUID(), UUID.randomUUID(), "ISSUED", "TRANSFER", a, 1, null); // different reservation
        assertPreflightFails(db, "inconsistent with their parent");
    }

    // ------------------------------------------------------------------ the enforced invariants (after V18)

    private String migrated() throws SQLException {
        String db = freshDatabaseAtV17();
        flyway(db, "18").migrate();
        return db;
    }

    private void assertRejected(String db, ThrowingRunnable r) {
        assertThatThrownBy(r::run).isInstanceOf(SQLException.class);
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void anOriginalTicketInsertedByAnyPathIsItsOwnRoot() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, UUID.randomUUID(), "ISSUED", "PURCHASE", null, 0, null);
        assertThat(count(db, "SELECT count(*) FROM tickets WHERE ticket_id = '" + a + "' AND root_ticket_id = ticket_id")).isEqualTo(1);
    }

    @Test
    void firstAndSecondTransferAreAccepted_aThirdIsRejectedByTheDatabase() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "ISSUED", "PURCHASE", null, 0, null);
        exec(db, "UPDATE tickets SET status='TRANSFERRED' WHERE ticket_id='" + a + "'");
        ticket(db, et[0], et[1], b, res, "ISSUED", "TRANSFER", a, 1, a);
        exec(db, "UPDATE tickets SET status='TRANSFERRED' WHERE ticket_id='" + b + "'");
        ticket(db, et[0], et[1], c, res, "ISSUED", "TRANSFER", b, 2, a);
        exec(db, "UPDATE tickets SET status='TRANSFERRED' WHERE ticket_id='" + c + "'");
        assertRejected(db, () -> ticket(db, et[0], et[1], d, res, "ISSUED", "TRANSFER", c, 3, a)); // CHECK transfer_count <= 2
    }

    @Test
    void aSecondReplacementOfTheSameParentIsRejected() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "TRANSFERRED", "PURCHASE", null, 0, null);
        ticket(db, et[0], et[1], UUID.randomUUID(), res, "TRANSFERRED", "TRANSFER", a, 1, a);
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), res, "VOID", "TRANSFER", a, 1, a)); // unique(transferred_from)
    }

    @Test
    void twoIssuedTicketsInOneLineageAreRejected() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "ISSUED", "PURCHASE", null, 0, null);
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), res, "ISSUED", "TRANSFER", a, 1, a)); // parent still ISSUED
    }

    @Test
    void selfReferenceAndOrphanParentAreRejected() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID x = UUID.randomUUID();
        assertRejected(db, () -> ticket(db, et[0], et[1], x, UUID.randomUUID(), "ISSUED", "TRANSFER", x, 1, x));
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), UUID.randomUUID(), "ISSUED", "TRANSFER", UUID.randomUUID(), 1, UUID.randomUUID()));
    }

    @Test
    void aReplacementMustAgreeWithItsParentOnRootCountEventAndReservation() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID(), other = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "TRANSFERRED", "PURCHASE", null, 0, null);
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), res, "ISSUED", "TRANSFER", a, 1, other));   // wrong root
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), UUID.randomUUID(), "ISSUED", "TRANSFER", a, 1, a)); // wrong reservation
        assertRejected(db, () -> ticket(db, et[0], et[1], UUID.randomUUID(), res, "ISSUED", "TRANSFER", a, 2, a));       // count skips
    }

    @Test
    void provenanceColumnsAreImmutableButStatusStillChanges() throws Exception {
        String db = migrated();
        var et = eventAndType(db);
        UUID res = UUID.randomUUID(), a = UUID.randomUUID();
        ticket(db, et[0], et[1], a, res, "ISSUED", "PURCHASE", null, 0, null);
        assertRejected(db, () -> exec(db, "UPDATE tickets SET reservation_id = gen_random_uuid() WHERE ticket_id='" + a + "'"));
        assertRejected(db, () -> exec(db, "UPDATE tickets SET transfer_count = 1 WHERE ticket_id='" + a + "'"));
        assertRejected(db, () -> exec(db, "UPDATE tickets SET root_ticket_id = gen_random_uuid() WHERE ticket_id='" + a + "'"));
        exec(db, "UPDATE tickets SET status='VOID', status_reason='x' WHERE ticket_id='" + a + "'");
        assertThat(count(db, "SELECT count(*) FROM tickets WHERE status='VOID'")).isEqualTo(1);
    }
}
