package com.ticketing.audit.persistence;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

/**
 * One isolated Testcontainers PostgreSQL per JVM (random port, never a shared Development database). The real provisioning script
 * scripts/postgres/01-audit-roles.sql creates the roles; Flyway then runs as audit_migrator and the application as audit_app.
 */
final class AuditPostgresSupport {
    static final String MIGRATOR_PW = "mig-" + UUID.randomUUID();
    static final String APP_PW = "app-" + UUID.randomUUID();
    static final String RO_PW = "ro-" + UUID.randomUUID();
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    static {
        PG.start();
        try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            String script = Files.readString(Path.of("scripts", "postgres", "01-audit-roles.sql"))
                    .replace("__AUDIT_MIGRATOR_PASSWORD__", MIGRATOR_PW).replace("__AUDIT_APP_PASSWORD__", APP_PW)
                    .replace("__AUDIT_READONLY_PASSWORD__", RO_PW);
            s.execute(script);
            s.execute("CREATE DATABASE audit_service OWNER audit_migrator");
        } catch (Exception e) {
            throw new IllegalStateException("cannot provision test database", e);
        }
        try (Connection c = DriverManager.getConnection(url(), PG.getUsername(), PG.getPassword()); Statement s = c.createStatement()) {
            s.execute("REVOKE ALL ON SCHEMA public FROM PUBLIC");
            s.execute("ALTER SCHEMA public OWNER TO audit_migrator");
        } catch (Exception e) {
            throw new IllegalStateException("cannot prepare schema", e);
        }
    }

    private AuditPostgresSupport() {
    }

    static String url() {
        return "jdbc:postgresql://" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/audit_service";
    }

    static Connection as(String user, String password) throws Exception {
        return DriverManager.getConnection(url(), user, password);
    }

    static void register(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", AuditPostgresSupport::url);
        r.add("spring.datasource.username", () -> "audit_app");
        r.add("spring.datasource.password", () -> APP_PW);
        r.add("spring.flyway.url", AuditPostgresSupport::url);
        r.add("spring.flyway.user", () -> "audit_migrator");
        r.add("spring.flyway.password", () -> MIGRATOR_PW);
    }
}
