package com.ticketing.audit.persistence;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E-13 assumptions on real Spring-managed transactions (DataSourceTransactionManager + TransactionTemplate over a Hikari pool of 4):
 * D-A rule 1 SUCCESS audit rows commit atomically with the business change (and vanish with it on rollback);
 * rule 2 a SUCCESS row is never written from REQUIRES_NEW before the outer transaction commits (it would survive a rollback);
 * rule 3 a DENIED row is written after the outer transaction released its connection; REQUIRES_NEW nested under an open outer
 * transaction exhausts the pool, and enlarging the pool only moves the cliff. Uses scratch tables in its own schema, never audit tables.
 */
class TransactionRulesIT {
    static HikariDataSource ds;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager tm;

    @BeforeAll
    static void setUp() throws Exception {
        try (var c = AuditPostgresSupport.as("audit_migrator", AuditPostgresSupport.MIGRATOR_PW); var s = c.createStatement()) {
            s.execute("CREATE SCHEMA IF NOT EXISTS e13");
            s.execute("CREATE TABLE e13.business(id BIGSERIAL PRIMARY KEY, note TEXT)");
            s.execute("CREATE TABLE e13.audit(id BIGSERIAL PRIMARY KEY, outcome TEXT, ref TEXT)");
        }
        ds = pool(4);
        jdbc = new JdbcTemplate(ds);
        tm = new DataSourceTransactionManager(ds);
    }

    static HikariDataSource pool(int size) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(AuditPostgresSupport.url());
        cfg.setUsername("audit_migrator");
        cfg.setPassword(AuditPostgresSupport.MIGRATOR_PW);
        cfg.setMaximumPoolSize(size);
        cfg.setMinimumIdle(size);
        cfg.setConnectionTimeout(1500);
        return new HikariDataSource(cfg);
    }

    @AfterAll
    static void tearDown() {
        ds.close();
    }

    private static TransactionTemplate template(DataSourceTransactionManager m, int propagation) {
        TransactionTemplate t = new TransactionTemplate(m);
        t.setPropagationBehavior(propagation);
        return t;
    }

    @Test
    void successAuditCommitsAtomicallyWithTheBusinessChangeAndRollsBackWithIt() {
        TransactionTemplate required = template(tm, TransactionDefinition.PROPAGATION_REQUIRED);
        required.executeWithoutResult(s -> {
            jdbc.update("INSERT INTO e13.business(note) VALUES ('committed')");
            jdbc.update("INSERT INTO e13.audit(outcome, ref) VALUES ('SUCCESS','committed')");
        });
        try {
            required.executeWithoutResult(s -> {
                jdbc.update("INSERT INTO e13.business(note) VALUES ('rolled-back')");
                jdbc.update("INSERT INTO e13.audit(outcome, ref) VALUES ('SUCCESS','rolled-back')");
                throw new IllegalStateException("business failure after both writes");
            });
        } catch (IllegalStateException expected) {
            // fall through
        }
        assertThat(jdbc.queryForList("SELECT note FROM e13.business ORDER BY id", String.class)).contains("committed").doesNotContain("rolled-back");
        assertThat(jdbc.queryForList("SELECT ref FROM e13.audit WHERE outcome='SUCCESS'", String.class)).contains("committed").doesNotContain("rolled-back");
    }

    @Test
    void aSuccessRowWrittenInRequiresNewBeforeTheOuterCommitSurvivesARollback_whichIsWhyItIsForbidden() {
        TransactionTemplate required = template(tm, TransactionDefinition.PROPAGATION_REQUIRED);
        TransactionTemplate requiresNew = template(tm, TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            required.executeWithoutResult(s -> {
                jdbc.update("INSERT INTO e13.business(note) VALUES ('phantom')");
                requiresNew.executeWithoutResult(n -> jdbc.update("INSERT INTO e13.audit(outcome, ref) VALUES ('SUCCESS','phantom')"));
                throw new IllegalStateException("outer fails after the inner audit committed");
            });
        } catch (IllegalStateException expected) {
            // fall through
        }
        assertThat(jdbc.queryForList("SELECT note FROM e13.business", String.class)).doesNotContain("phantom");
        assertThat(jdbc.queryForList("SELECT ref FROM e13.audit WHERE outcome='SUCCESS'", String.class))
                .as("a SUCCESS audit for an action that never happened - exactly the integrity failure the rule prevents").contains("phantom");
    }

    @Test
    void deniedAuditAfterTheOuterTransactionReleasedItsConnectionWorksUnderLoadOnAPoolOfFour() throws Exception {
        TransactionTemplate required = template(tm, TransactionDefinition.PROPAGATION_REQUIRED);
        TransactionTemplate fresh = template(tm, TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        AtomicInteger ok = new AtomicInteger();
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService ex = Executors.newFixedThreadPool(16);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            int n = i;
            fs.add(ex.submit(() -> {
                try {
                    try {
                        required.executeWithoutResult(s -> {
                            jdbc.queryForObject("SELECT 1", Integer.class);
                            throw new SecurityException("denied " + n);
                        });
                    } catch (SecurityException denied) {
                        // outer transaction ended and returned its connection; only now is the DENIED audit written
                        fresh.executeWithoutResult(a -> jdbc.update("INSERT INTO e13.audit(outcome, ref) VALUES ('DENIED', ?)", "load-" + n));
                        ok.incrementAndGet();
                    }
                } catch (Throwable t) {
                    failures.add(t);
                }
            }));
        }
        for (Future<?> f : fs) {
            f.get(60, TimeUnit.SECONDS);
        }
        ex.shutdownNow();
        assertThat(failures).isEmpty();
        assertThat(ok.get()).isEqualTo(64);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM e13.audit WHERE ref LIKE 'load-%'", Long.class)).isEqualTo(64L);
    }

    @Test
    void requiresNewNestedUnderAnOpenOuterConnectionExhaustsThePool_andABiggerPoolOnlyMovesTheCliff() throws Exception {
        assertThat(starvedThreads(ds, 4)).as("pool 4, 4 concurrent outer transactions each needing a second connection").isPositive();
        try (HikariDataSource bigger = pool(8)) {
            assertThat(starvedThreads(bigger, 8)).as("pool 8 starves identically once concurrency equals the pool").isPositive();
        }
    }

    /** Runs {@code concurrency} outer transactions that all hold a connection, then each asks for a nested REQUIRES_NEW. */
    private static int starvedThreads(HikariDataSource source, int concurrency) throws Exception {
        DataSourceTransactionManager m = new DataSourceTransactionManager(source);
        JdbcTemplate j = new JdbcTemplate(source);
        TransactionTemplate required = template(m, TransactionDefinition.PROPAGATION_REQUIRED);
        TransactionTemplate fresh = template(m, TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        CyclicBarrier allHoldAConnection = new CyclicBarrier(concurrency);
        AtomicInteger starved = new AtomicInteger();
        ExecutorService ex = Executors.newFixedThreadPool(concurrency);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < concurrency; i++) {
            fs.add(ex.submit(() -> {
                try {
                    required.executeWithoutResult(s -> {
                        j.queryForObject("SELECT 1", Integer.class);
                        try {
                            allHoldAConnection.await(10, TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                        fresh.executeWithoutResult(a -> j.queryForObject("SELECT 1", Integer.class));
                    });
                } catch (Exception e) {
                    if (String.valueOf(e).contains("Connection is not available") || String.valueOf(e.getCause()).contains("Connection is not available")
                            || e.getClass().getName().contains("CannotCreateTransaction")) {
                        starved.incrementAndGet();
                    }
                }
            }));
        }
        for (Future<?> f : fs) {
            f.get(60, TimeUnit.SECONDS);
        }
        ex.shutdownNow();
        return starved.get();
    }
}
