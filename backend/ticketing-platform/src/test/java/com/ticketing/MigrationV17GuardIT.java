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
 * V17 on isolated PostgreSQL databases (one per scenario, never the main database): guard-and-fail on every incompatible
 * legacy payment shape (nothing changes, no V17 history row), and a consistent legacy dataset migrating with only derived
 * columns back-filled (SUP-MG-01..08, SUP-ENV-02).
 */
class MigrationV17GuardIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void start() {
        pg.start();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    private String freshDatabaseAtV16() throws SQLException {
        String db = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + db);
        }
        flyway(db, "16").migrate();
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

    private String text(String db, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url(db), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void payment(String db, String status, String provider, long amount, String completed, String extraCols, String extraVals) throws SQLException {
        exec(db, ("INSERT INTO payment_requests(payment_request_id,reservation_id,amount_cents,status,provider,completed_at%s) VALUES "
                + "('%s','%s',%d,'%s','%s',%s%s)").formatted(extraCols, UUID.randomUUID(), UUID.randomUUID(), amount, status, provider,
                completed, extraVals));
    }

    private void payment(String db, String status, String provider, long amount, String completed) throws SQLException {
        payment(db, status, provider, amount, completed, "", "");
    }

    private void assertGuardFails(String db, String expectedMessagePart) throws SQLException {
        long rows = count(db, "SELECT count(*) FROM payment_requests");
        assertThatThrownBy(() -> flyway(db, "17").migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("V17 guard").hasMessageContaining(expectedMessagePart);
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='17' AND success")).isZero();
        assertThat(count(db, "SELECT count(*) FROM pg_constraint WHERE conname LIKE 'chk_pr_%'")).isZero();
        assertThat(count(db, "SELECT count(*) FROM payment_requests")).isEqualTo(rows);
    }

    @Test
    void anUnsupportedStatusStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "LOST", "MOCK", 100, "now()");
        assertGuardFails(db, "unsupported payment status");
    }

    @Test
    void anUnsupportedProviderStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "STRIPE", 100, "now()");
        assertGuardFails(db, "unsupported payment provider");
    }

    @Test
    void aFreePaymentWithAnAmountOrAPaidPaymentWithoutOneStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "FREE", 500, "now()");
        assertGuardFails(db, "FREE/amount");
        String db2 = freshDatabaseAtV16();
        payment(db2, "COMPLETED", "MOCK", 0, "now()");
        assertGuardFails(db2, "FREE/amount");
    }

    @Test
    void aVnpayAmountAboveTwelveDigitsStopsTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "PENDING", "VNPAY", 1_000_000_000_000L, "NULL", ",txn_ref,provider_created_at,pay_expires_at",
                ",'T1','20260101000000', now()");
        assertGuardFails(db, "above 12 digits");
    }

    @Test
    void settledPaymentsWithoutACompletionTimeAndPendingOnesWithOneStopTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "MOCK", 100, "NULL");
        assertGuardFails(db, "without completed_at");
        String db2 = freshDatabaseAtV16();
        payment(db2, "PENDING", "MOCK", 100, "now()");
        assertGuardFails(db2, "PENDING payments with completed_at");
    }

    @Test
    void aRefundedMockPaymentStopsTheMigrationAndIsNeverRewritten() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "REFUNDED", "MOCK", 100, "now()", ",refunded_at", ",now()");
        assertGuardFails(db, "not confirmed VNPAY refunds");
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE status='REFUNDED' AND provider='MOCK'")).isEqualTo(1);
    }

    @Test
    void aRejectedRefundWithoutARequestIdAndDuplicateRefundIdsStopTheMigration() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "VNPAY", 100, "now()", ",txn_ref,provider_created_at,pay_expires_at,refund_rejected",
                ",'T2','20260101000000', now(), true");
        assertGuardFails(db, "refund_rejected without refund_request_id");

        String db2 = freshDatabaseAtV16();
        UUID dup = UUID.randomUUID();
        for (String ref : new String[]{"A1", "A2"}) {
            payment(db2, "COMPLETED", "VNPAY", 100, "now()", ",txn_ref,provider_created_at,pay_expires_at,refund_request_id",
                    ",'" + ref + "','20260101000000', now(), '" + dup + "'");
        }
        assertGuardFails(db2, "duplicate refund_request_id");
    }

    @Test
    void aConsistentLegacyDatasetMigratesWithOnlyDerivedColumnsBackfilledAndIsNotReapplied() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "MOCK", 5_000_000, "now()");
        payment(db, "FAILED", "MOCK", 5_000_000, "now()");
        payment(db, "COMPLETED", "FREE", 0, "now()");
        payment(db, "PENDING", "VNPAY", 7_000_000, "NULL", ",txn_ref,provider_created_at,pay_expires_at",
                ",'LEG1','20260101000000', now()");
        long sum = count(db, "SELECT COALESCE(sum(amount_cents),0) FROM payment_requests");
        String before = text(db, "SELECT string_agg(status || provider || amount_cents, ',' ORDER BY id) FROM payment_requests");

        flyway(db, "17").migrate();

        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='17' AND success")).isEqualTo(1);
        assertThat(count(db, "SELECT COALESCE(sum(amount_cents),0) FROM payment_requests")).isEqualTo(sum);
        assertThat(text(db, "SELECT string_agg(status || provider || amount_cents, ',' ORDER BY id) FROM payment_requests")).isEqualTo(before);
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE provider='MOCK' AND provider_environment='MOCK_SIMULATED'")).isEqualTo(2);
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE provider='FREE' AND provider_environment='FREE'")).isEqualTo(1);
        // legacy VNPAY is never attributed to the current configuration
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE provider='VNPAY' AND provider_environment='UNKNOWN_LEGACY'")).isEqualTo(1);
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE reconciliation_state='SCHEDULED' AND next_query_at IS NOT NULL")).isEqualTo(1);
        assertThat(count(db, "SELECT count(*) FROM payment_requests WHERE refund_state='NONE'")).isEqualTo(4);

        flyway(db, "17").migrate(); // second run is a no-op
        assertThat(count(db, "SELECT count(*) FROM flyway_schema_history WHERE version='17'")).isEqualTo(1);
        assertThat(flyway(db, "17").info().current().getVersion().getVersion()).isEqualTo("17");
    }

    @Test
    void triggersConstraintsAndIndexesEnforceTheDesign() throws Exception {
        String db = freshDatabaseAtV16();
        payment(db, "COMPLETED", "MOCK", 100, "now()");
        flyway(db, "17").migrate();

        // illegal status transition refused, legal one accepted
        assertThatThrownBy(() -> exec(db, "UPDATE payment_requests SET status='PENDING'")).hasMessageContaining("illegal payment status transition");
        exec(db, "UPDATE payment_requests SET status='REFUND_REQUIRED'");
        // MOCK is never REFUNDED
        assertThatThrownBy(() -> exec(db, "UPDATE payment_requests SET status='REFUNDED', refunded_at=now()")).hasMessageContaining("chk_pr_refunded");
        // environment immutable once attributed
        assertThatThrownBy(() -> exec(db, "UPDATE payment_requests SET provider_environment='VNPAY_SANDBOX'")).hasMessageContaining("immutable");

        // cases: dedup among non-closed only; dispositions append-only
        String pid = text(db, "SELECT payment_request_id::text FROM payment_requests");
        String caseSql = "INSERT INTO payment_financial_cases(payment_request_id,reservation_id,case_type,severity,provider_environment,ack_due_at,action_due_at,summary)"
                + " VALUES ('%s','%s','REFUND_REQUIRED_OBLIGATION','HIGH','MOCK_SIMULATED', now(), now(), 's')";
        exec(db, caseSql.formatted(pid, UUID.randomUUID()));
        assertThatThrownBy(() -> exec(db, caseSql.formatted(pid, UUID.randomUUID()))).hasMessageContaining("uq_pfc_open_dedup");
        exec(db, "INSERT INTO payment_dispositions(case_id,action,actor,actor_role,previous_state,new_state) SELECT case_id,'SYSTEM_OPENED','system','SYSTEM','OPEN','OPEN' FROM payment_financial_cases");
        assertThatThrownBy(() -> exec(db, "UPDATE payment_dispositions SET reason='x'")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> exec(db, "DELETE FROM payment_dispositions")).hasMessageContaining("append-only");
        // closing needs a reason, then an identical case may be reopened
        assertThatThrownBy(() -> exec(db, "UPDATE payment_financial_cases SET state='CLOSED'")).hasMessageContaining("chk_pfc_closed");
        exec(db, "UPDATE payment_financial_cases SET state='CLOSED', closed_at=now(), close_reason='NON_FINANCIAL_MOCK'");
        exec(db, caseSql.formatted(pid, UUID.randomUUID()));

        assertThat(count(db, "SELECT count(*) FROM pg_indexes WHERE indexname IN ('uq_pr_refund_request_id','idx_pr_recon_due','idx_pr_claim_expiry','idx_pr_refund_active','idx_pr_env_status','uq_pfc_open_dedup','idx_pfc_queue')")).isEqualTo(7);
    }
}
