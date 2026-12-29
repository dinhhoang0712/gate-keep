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
 * V14 on isolated PostgreSQL databases (one per scenario, never the main database): guard-and-fail on every incompatible
 * legacy shape (nothing is changed, no V14 history row), and a clean legacy dataset migrating without touching existing
 * rows except the documented NULL-category backfill.
 */
class MigrationV14GuardIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String freshDatabaseAtV13() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "13").migrate();
        return db;
    }

    private Flyway flyway(String db, String target) {
        return Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }

    private String url(String db) {
        return pg.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
    }

    private Connection open(String db) throws SQLException {
        return DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword());
    }

    private void exec(String db, String sql) throws SQLException {
        try (Connection c = open(db); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private long count(String db, String sql) throws SQLException {
        try (Connection c = open(db); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static final String EVENT = "INSERT INTO events(event_id,name,venue,starts_at,ends_at,status,created_at,organizer_id,category) VALUES "
            + "('%s','E','V', now()+interval '10 day', %s, '%s', now(), 'o@x.com', %s)";

    private String eventSql(UUID id, String ends, String status, String category) {
        return EVENT.formatted(id, ends, status, category);
    }

    private String typeSql(UUID eventId, long price, String validFrom, String validUntil) {
        return ("INSERT INTO ticket_types(ticket_type_id,event_id,name,price_cents,quota,issued_count,reserved_count,valid_from,valid_until,created_at,max_entries,bundle_size) "
                + "VALUES ('%s','%s','T',%d,10,0,0,%s,%s,now(),1,1)").formatted(UUID.randomUUID(), eventId, price, validFrom, validUntil);
    }

    private void assertGuardFailsAndNothingChanges(String db, String expectedMessagePart) throws SQLException {
        long events = count(db, "SELECT count(*) FROM events");
        long types = count(db, "SELECT count(*) FROM ticket_types");
        assertThatThrownBy(() -> flyway(db, "14").migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("BATCH-03 guard").hasMessageContaining(expectedMessagePart);
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='14' AND success")).isZero();
        assertThat(count(db, "SELECT count(*) FROM information_schema.columns WHERE table_name='events' AND column_name='cancelled_at'")).isZero();
        assertThat(count(db, "SELECT count(*) FROM events")).isEqualTo(events);
        assertThat(count(db, "SELECT count(*) FROM ticket_types")).isEqualTo(types);
    }

    @Test
    void anUnsupportedEventStatusStopsTheMigrationWithoutChangingAnything() throws Exception {
        String db = freshDatabaseAtV13();
        exec(db, eventSql(UUID.randomUUID(), "now()+interval '11 day'", "ARCHIVED", "'MUSIC'"));
        assertGuardFailsAndNothingChanges(db, "unsupported status");
    }

    @Test
    void anUnsupportedCategoryStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV13();
        exec(db, eventSql(UUID.randomUUID(), "now()+interval '11 day'", "PUBLISHED", "'JAZZ'"));
        assertGuardFailsAndNothingChanges(db, "unsupported category");
    }

    @Test
    void anEventThatEndsBeforeItStartsStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV13();
        exec(db, eventSql(UUID.randomUUID(), "now()+interval '9 day'", "PUBLISHED", "'MUSIC'"));
        assertGuardFailsAndNothingChanges(db, "ends_at");
    }

    @Test
    void aNegativeLegacyPriceStopsTheMigrationAndIsNeverRewritten() throws Exception {
        String db = freshDatabaseAtV13();
        UUID e = UUID.randomUUID();
        exec(db, eventSql(e, "now()+interval '11 day'", "PUBLISHED", "'MUSIC'"));
        exec(db, typeSql(e, -5, "now()", "now()+interval '5 day'"));
        assertGuardFailsAndNothingChanges(db, "negative price");
        assertThat(count(db, "SELECT count(*) FROM ticket_types WHERE price_cents = -5")).isEqualTo(1); // financial data untouched
    }

    @Test
    void anEmptyValidityWindowStopsTheMigrationAndIsNeverRewritten() throws Exception {
        String db = freshDatabaseAtV13();
        UUID e = UUID.randomUUID();
        exec(db, eventSql(e, "now()+interval '11 day'", "PUBLISHED", "'MUSIC'"));
        exec(db, typeSql(e, 1000, "now()+interval '5 day'", "now()+interval '5 day'"));
        assertGuardFailsAndNothingChanges(db, "validity window");
        assertThat(count(db, "SELECT count(*) FROM ticket_types WHERE valid_until = valid_from")).isEqualTo(1);
    }

    @Test
    void aCompatibleLegacyDatasetMigratesAndOnlyNullCategoriesAreBackfilled() throws Exception {
        String db = freshDatabaseAtV13();
        UUID withCategory = UUID.randomUUID();
        UUID noCategory = UUID.randomUUID();
        exec(db, eventSql(withCategory, "now()+interval '11 day'", "PUBLISHED", "'SPORTS'"));
        exec(db, eventSql(noCategory, "now()+interval '12 day'", "DRAFT", "NULL"));
        // a legitimately free ticket type whose validity window lies outside the event (legacy shape that must survive)
        exec(db, typeSql(withCategory, 0, "now()-interval '30 day'", "now()+interval '60 day'"));
        exec(db, typeSql(withCategory, 500000, "now()", "now()+interval '20 day'"));
        long typesBefore = count(db, "SELECT count(*) FROM ticket_types");
        long priceSumBefore = count(db, "SELECT sum(price_cents) FROM ticket_types");

        flyway(db, "14").migrate();
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='14' AND success")).isEqualTo(1);

        assertThat(count(db, "SELECT count(*) FROM events WHERE event_id='" + withCategory + "' AND category='SPORTS'")).isEqualTo(1);
        assertThat(count(db, "SELECT count(*) FROM events WHERE event_id='" + noCategory + "' AND category='OTHER'")).isEqualTo(1);
        assertThat(count(db, "SELECT count(*) FROM events WHERE cancelled_at IS NOT NULL OR cancel_reason IS NOT NULL OR cancelled_by IS NOT NULL")).isZero();
        assertThat(count(db, "SELECT count(*) FROM ticket_types")).isEqualTo(typesBefore);
        assertThat(count(db, "SELECT sum(price_cents) FROM ticket_types")).isEqualTo(priceSumBefore);
        assertThat(count(db, "SELECT count(*) FROM pg_constraint WHERE conname IN ('chk_events_status','chk_events_category','chk_events_window','chk_events_cancel_metadata','chk_ticket_types_price','chk_ticket_types_window') AND convalidated")).isEqualTo(6);
        assertThat(count(db, "SELECT count(*) FROM pg_indexes WHERE indexname='idx_events_organizer_lower'")).isEqualTo(1);

        // re-running is a no-op (forward-only, already applied)
        assertThat(flyway(db, "14").migrate().migrationsExecuted).isZero();
    }
}
