package com.ticketing.audit.persistence;

import org.springframework.test.context.DynamicPropertyRegistry;

/** Public bridge to the package-private container support so other test packages share the one isolated PostgreSQL. */
public final class AuditPostgresSupportAccess {
    private AuditPostgresSupportAccess() {
    }

    public static void register(DynamicPropertyRegistry r) {
        AuditPostgresSupport.register(r);
    }

    public static java.sql.Connection as(String user, String password) throws Exception {
        return AuditPostgresSupport.as(user, password);
    }

    public static String migratorPassword() {
        return AuditPostgresSupport.MIGRATOR_PW;
    }
}
