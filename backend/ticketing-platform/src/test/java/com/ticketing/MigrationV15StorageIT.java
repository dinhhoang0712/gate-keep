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

/** V15 on an isolated PostgreSQL database: additive, keeps existing BYTEA rows intact and servable (LEGACY), enforces the new shape. */
class MigrationV15StorageIT {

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
        return Flyway.configure().dataSource(url(db), pg.getUsername(), pg.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }

    private Connection open(String db) throws SQLException {
        return DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword());
    }

    private String freshDatabaseAtV14() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "14").migrate();
        return db;
    }

    @Test
    void legacyRowsKeepTheirBytesAndIdentifiersAndStayLegacy() throws Exception {
        String db = freshDatabaseAtV14();
        UUID id = UUID.randomUUID();
        try (Connection c = open(db); var ps = c.prepareStatement("INSERT INTO event_images(image_id, content_type, content) VALUES (?, 'image/png', ?)")) {
            ps.setObject(1, id);
            ps.setBytes(2, new byte[]{1, 2, 3, 4, 5});
            ps.executeUpdate();
        }
        var result = flyway(db, "15").migrate();
        assertThat(result.migrationsExecuted).isEqualTo(1);
        try (Connection c = open(db); Statement s = c.createStatement();
             var rs = s.executeQuery("SELECT status, content_type, content, bucket, object_key FROM event_images WHERE image_id='" + id + "'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("LEGACY");
            assertThat(rs.getString(2)).isEqualTo("image/png");
            assertThat(rs.getBytes(3)).containsExactly(1, 2, 3, 4, 5);
            assertThat(rs.getString(4)).isNull();
            assertThat(rs.getString(5)).isNull();
        }
        // Re-running changes nothing.
        assertThat(flyway(db, "15").migrate().migrationsExecuted).isZero();
    }

    @Test
    void theNewShapeIsEnforcedByConstraints() throws Exception {
        String db = freshDatabaseAtV14();
        flyway(db, "15").migrate();
        try (Connection c = open(db); Statement s = c.createStatement()) {
            // object-storage row: no bytes, bucket + key present
            s.execute("INSERT INTO event_images(image_id, content_type, status, bucket, object_key) VALUES ('" + UUID.randomUUID() + "','image/jpeg','PENDING','b','events/x/banner.jpg')");
            // LEGACY without bytes is invalid
            assertThatThrownBy(() -> s.execute("INSERT INTO event_images(image_id, content_type, status) VALUES ('" + UUID.randomUUID() + "','image/png','LEGACY')"))
                    .hasMessageContaining("chk_event_images_storage");
            // non-legacy row must not also carry bytes, and must name its object
assertThatThrownBy(() -> s.execute("INSERT INTO event_images(image_id, content_type, content, status, bucket, object_key, thumbnail_object_key, size_bytes, sha256, thumbnail_size_bytes, thumbnail_sha256) VALUES ('" + UUID.randomUUID() + "','image/jpeg','\\x01','READY','b','k','t',1,'" + "a".repeat(64) + "',1,'" + "b".repeat(64) + "')"))
                    .hasMessageContaining("chk_event_images_storage");
            assertThatThrownBy(() -> s.execute("INSERT INTO event_images(image_id, content_type, status) VALUES ('" + UUID.randomUUID() + "','image/jpeg','PENDING')"))
                    .hasMessageContaining("chk_event_images_storage");
            // READY requires checksums and sizes
            assertThatThrownBy(() -> s.execute("INSERT INTO event_images(image_id, content_type, status, bucket, object_key) VALUES ('" + UUID.randomUUID() + "','image/jpeg','READY','b','k')"))
                    .hasMessageContaining("chk_event_images_ready");
            assertThatThrownBy(() -> s.execute("INSERT INTO event_images(image_id, content_type, status, bucket, object_key) VALUES ('" + UUID.randomUUID() + "','image/jpeg','BOGUS','b','k')"))
                    .hasMessageContaining("chk_event_images_status");
        }
    }
}
