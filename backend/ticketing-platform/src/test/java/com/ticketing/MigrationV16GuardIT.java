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
 * V16 on isolated PostgreSQL databases (one per scenario, never the main database): guard-and-fail on every incompatible
 * legacy shape (nothing changes, no V16 history row) and a clean legacy dataset migrating without touching existing rows.
 */
class MigrationV16GuardIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String freshDatabaseAtV15() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "15").migrate();
        return db;
    }

    private Flyway flyway(String db, String target) {
        return Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword())
                .locations("classpath:db/migration").target(target).load();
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
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private UUID event(String db) throws SQLException {
        UUID id = UUID.randomUUID();
        exec(db, "INSERT INTO events(event_id,name,venue,starts_at,ends_at,status,created_at,organizer_id,category) VALUES "
                + "('" + id + "','E','V', now()+interval '10 day', now()+interval '11 day', 'PUBLISHED', now(), 'o@x.com', 'MUSIC')");
        return id;
    }

    private UUID type(String db, UUID eventId, int issued, int reserved) throws SQLException {
        UUID id = UUID.randomUUID();
        exec(db, ("INSERT INTO ticket_types(ticket_type_id,event_id,name,price_cents,quota,issued_count,reserved_count,valid_from,valid_until,created_at,max_entries,bundle_size) "
                + "VALUES ('%s','%s','T',1000,10,%d,%d,now(),now()+interval '5 day',now(),1,1)").formatted(id, eventId, issued, reserved));
        return id;
    }

    private void ticket(String db, UUID eventId, UUID typeId, String status, long price) throws SQLException {
        exec(db, ("INSERT INTO tickets(ticket_id,ticket_type_id,event_id,status,reservation_id,reservation_expires_at,valid_from,valid_until,created_at,price_cents,owner_email) "
                + "VALUES ('%s','%s','%s','%s','%s', now()+interval '1 hour', now(), now()+interval '5 day', now(), %d, 'o@x.com')")
                .formatted(UUID.randomUUID(), typeId, eventId, status, UUID.randomUUID(), price));
    }

    private void assertGuardFails(String db, String expectedMessagePart) throws SQLException {
        long tickets = count(db, "SELECT count(*) FROM tickets");
        assertThatThrownBy(() -> flyway(db, "16").migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("BATCH-04 guard").hasMessageContaining(expectedMessagePart);
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='16' AND success")).isZero();
        assertThat(count(db, "SELECT count(*) FROM pg_constraint WHERE conname IN ('chk_tickets_status','chk_tickets_price','chk_ticket_types_issued_nonneg')")).isZero();
        assertThat(count(db, "SELECT count(*) FROM tickets")).isEqualTo(tickets);
    }

    @Test
    void anUnsupportedTicketStatusStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV15();
        UUID e = event(db);
        UUID t = type(db, e, 0, 0);
        ticket(db, e, t, "LOST", 100);
        assertGuardFails(db, "unsupported status");
    }

    @Test
    void aNegativeTicketPriceStopsTheMigrationAndIsNeverRewritten() throws Exception {
        String db = freshDatabaseAtV15();
        UUID e = event(db);
        UUID t = type(db, e, 0, 0);
        ticket(db, e, t, "CANCELLED", -7);
        assertGuardFails(db, "negative price");
        assertThat(count(db, "SELECT count(*) FROM tickets WHERE price_cents = -7")).isEqualTo(1);
    }

    @Test
    void aNegativeIssuedCountStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV15();
        type(db, event(db), -1, 0);
        assertGuardFails(db, "negative issued_count");
    }

    @Test
    void aReservedCountThatDisagreesWithTheHeldTicketsStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV15();
        UUID e = event(db);
        type(db, e, 0, 3); // claims 3 held, none exist
        assertGuardFails(db, "reserved_count");
    }

    @Test
    void aConsistentDatasetMigratesKeepsCumulativeIssuedCountAndIsNotReapplied() throws Exception {
        String db = freshDatabaseAtV15();
        UUID e = event(db);
        // issued_count is cumulative history: 5 sold, 3 since refunded/voided/transferred -> must NOT be reconciled to ISSUED tickets
        UUID t = type(db, e, 5, 2);
        ticket(db, e, t, "RESERVED", 500);
        ticket(db, e, t, "RESERVED", 500);
        ticket(db, e, t, "ISSUED", 500);
        ticket(db, e, t, "REFUNDED", 500);
        ticket(db, e, t, "VOID", 0);
        long priceSum = count(db, "SELECT sum(price_cents) FROM tickets");
        long rowsBefore = count(db, "SELECT sum(hashtext(t::text)) FROM tickets t");     // DB-11: every ticket row, byte for byte
        long typesBefore = count(db, "SELECT sum(hashtext(t::text)) FROM ticket_types t");

        flyway(db, "16").migrate();
        assertThat(count(db, "SELECT sum(hashtext(t::text)) FROM tickets t")).as("ticket rows identical after V16").isEqualTo(rowsBefore);
        assertThat(count(db, "SELECT sum(hashtext(t::text)) FROM ticket_types t")).as("ticket_type rows identical after V16").isEqualTo(typesBefore);

        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='16' AND success")).isEqualTo(1);
        assertThat(count(db, "SELECT count(*) FROM pg_constraint WHERE conname IN ('chk_tickets_status','chk_tickets_price','chk_ticket_types_issued_nonneg') AND convalidated")).isEqualTo(3);
        assertThat(count(db, "SELECT count(*) FROM pg_indexes WHERE indexname IN ('idx_tickets_reserved_owner','idx_tickets_reserved_expiry','idx_tickets_reserved_id')")).isEqualTo(3);
        assertThat(count(db, "SELECT issued_count FROM ticket_types WHERE ticket_type_id='" + t + "'")).isEqualTo(5);
        assertThat(count(db, "SELECT sum(price_cents) FROM tickets")).isEqualTo(priceSum);
        assertThatThrownBy(() -> exec(db, "UPDATE ticket_types SET issued_count = -1")).hasMessageContaining("chk_ticket_types_issued_nonneg");
        assertThatThrownBy(() -> exec(db, "UPDATE tickets SET status = 'LOST'")).hasMessageContaining("chk_tickets_status");
        assertThat(flyway(db, "16").migrate().migrationsExecuted).isZero();
    }
}
