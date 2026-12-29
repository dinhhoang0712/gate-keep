package com.ticketing.identity.audit.relay;

import com.ticketing.identity.audit.AuditActor;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.AuditRecordingException;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WP12-04 source ledger, recorder and relay against a real PostgreSQL (isolated Testcontainer, never a shared database) with a
 * deliberately small connection pool, so nested-connection starvation would show up as a hang instead of being hidden by pool size.
 * Kafka is replaced by a fake sender here; the real-broker publication test lives in {@link AuditRelayKafkaIT}.
 */
class AuditLedgerIT {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static AnnotationConfigApplicationContext ctx;
    private static HikariDataSource ds;
    private static JdbcTemplate jdbc;
    private static IdentityAuditRecorder recorder;
    private static PlatformTransactionManager tm;

    @Configuration
    @EnableTransactionManagement
    static class Cfg {
        @Bean
        HikariDataSource dataSource() {
            HikariDataSource d = new HikariDataSource();
            d.setJdbcUrl(PG.getJdbcUrl());
            d.setUsername(PG.getUsername());
            d.setPassword(PG.getPassword());
            d.setMaximumPoolSize(2);
            d.setConnectionTimeout(4000);
            return d;
        }

        @Bean
        JdbcTemplate jdbcTemplate(HikariDataSource d) {
            return new JdbcTemplate(d);
        }

        @Bean
        PlatformTransactionManager transactionManager(HikariDataSource d) {
            return new DataSourceTransactionManager(d);
        }

        @Bean
        IdentityAuditRecorder recorder(JdbcTemplate j, PlatformTransactionManager t) {
            return new IdentityAuditRecorder(j, t, 32768);
        }
    }

    @BeforeAll
    static void start() {
        PG.start();
        Flyway.configure().dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").load().migrate();
        ctx = new AnnotationConfigApplicationContext(Cfg.class);
        ds = ctx.getBean(HikariDataSource.class);
        jdbc = ctx.getBean(JdbcTemplate.class);
        recorder = ctx.getBean(IdentityAuditRecorder.class);
        tm = ctx.getBean(PlatformTransactionManager.class);
    }

    @AfterAll
    static void stop() {
        ctx.close();
        PG.stop();
    }

    @BeforeEach
    void clean() {
        jdbc.execute("ALTER TABLE audit_source_event DISABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.execute("DELETE FROM audit_delivery_state");
        jdbc.execute("DELETE FROM audit_source_event");
        jdbc.execute("ALTER TABLE audit_source_event ENABLE TRIGGER trg_audit_source_event_no_update_delete");
        MDC.clear();
    }

    private static AuditFact registered() {
        return AuditFact.of("USER_REGISTERED", "SUCCESS", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                .after("status", "ACTIVE", "roles", "USER", "email_verified", false).build();
    }

    private static long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    // ---------------------------------------------------------------- ledger schema

    @Test
    void ledgerIsAppendOnlyAndDeliveryStateKeepsItsShape() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_source_event SET fingerprint = repeat('a',64) WHERE event_id = ?", id))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_source_event WHERE event_id = ?", id)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE audit_source_event CASCADE")).hasMessageContaining("append-only");
        assertThat(count("audit_source_event")).isEqualTo(1);

        assertThatThrownBy(() -> jdbc.update("UPDATE audit_delivery_state SET status = 'CLAIMED' WHERE event_id = ?", id))
                .as("CLAIMED without token and lease violates the shape check").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_delivery_state SET status = 'PUBLISHED' WHERE event_id = ?", id))
                .as("PUBLISHED without published_at violates the shape check").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_delivery_state SET status = 'WEIRD' WHERE event_id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO audit_delivery_state (event_id) VALUES (?)", UUID.randomUUID()))
                .as("delivery state needs a source event").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void eventIdAndSourceSeqCollisionsAreRejectedByTheDatabase() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        Long seq = jdbc.queryForObject("SELECT source_seq FROM audit_source_event WHERE event_id = ?", Long.class, id);
        String fp = "b".repeat(64);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO audit_source_event (source_seq, event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?,?,?,?,?::jsonb,now())",
                seq + 1000, id, "1.0", fp, "{}")).as("same event id, different sequence").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO audit_source_event (source_seq, event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?,?,?,?,?::jsonb,now())",
                seq, UUID.randomUUID(), "1.0", fp, "{}")).as("same sequence, different event id").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO audit_source_event (event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?,?,?,?::jsonb,now())",
                UUID.randomUUID(), "1.0", "NOT-HEX", "{}")).as("malformed fingerprint").isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count("audit_source_event")).isEqualTo(1);
    }

    @Test
    void concurrentRecordingYieldsUniqueEventIdsAndSequences() throws Exception {
        int threads = 8;
        int each = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                for (int i = 0; i < each; i++) {
                    tx(() -> recorder.recordInTransaction(registered()));
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertThat(count("audit_source_event")).isEqualTo(threads * each);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT source_seq) FROM audit_source_event", Long.class)).isEqualTo(threads * each);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT event_id) FROM audit_source_event", Long.class)).isEqualTo(threads * each);
        assertThat(count("audit_delivery_state")).isEqualTo(threads * each);
    }

    // ---------------------------------------------------------------- recorder transaction semantics

    @Test
    void successEventCommitsWithTheBusinessTransactionAndRollsBackWithIt() {
        UUID kept = tx(() -> recorder.recordInTransaction(registered()));
        assertThat(count("audit_source_event")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE event_id = ?", Long.class, kept)).isEqualTo(1);

        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            recorder.recordInTransaction(registered());
            throw new IllegalStateException("business failure after the audit row was written");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(count("audit_source_event")).as("no false SUCCESS event for a rolled-back action").isEqualTo(1);
        assertThat(count("audit_delivery_state")).isEqualTo(1);
    }

    @Test
    void successRecordingWithoutABusinessTransactionIsRefusedNotSilentlyCommitted() {
        assertThatThrownBy(() -> recorder.recordInTransaction(registered())).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(count("audit_source_event")).isZero();
    }

    @Test
    void durableRecordingRefusesToRunInsideATransactionAndWorksOutsideOne() {
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> recorder.recordDurably(registered())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outer transaction");
        assertThat(count("audit_source_event")).isZero();
        UUID id = recorder.recordDurably(registered());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE event_id = ?", Long.class, id)).isEqualTo(1);
    }

    @Test
    void deniedFactAfterARolledBackBusinessTransactionIsDurable() {
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            throw new IllegalStateException("conflict");
        })).isInstanceOf(IllegalStateException.class);
        UUID denied = recorder.recordDurably(AuditFact.of("ROLE_CHANGED", "DENIED", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                .reason("LAST_ADMIN_PROTECTION").build());
        assertThat(jdbc.queryForObject("SELECT envelope->>'outcome' FROM audit_source_event WHERE event_id = ?", String.class, denied)).isEqualTo("DENIED");
    }

    @Test
    void connectionPoolOfTwoDoesNotStarveWhenBusinessAndDurableRecordingAreSequenced() throws Exception {
        // pool size 2, 12 concurrent callers: each does a business transaction (1 connection) and then a durable denial (1 connection)
        // strictly one after the other. A nested REQUIRES_NEW design would need 2 connections per caller and deadlock here.
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            futures.add(pool.submit(() -> {
                tx(() -> recorder.recordInTransaction(registered()));
                recorder.recordDurably(AuditFact.of("LOGIN", "FAILURE", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                        .reason("INVALID_CREDENTIALS").metadata("auth_method", "PASSWORD").build());
            }));
        }
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertThat(count("audit_source_event")).isEqualTo(callers * 2L);
    }

    // ---------------------------------------------------------------- contract enforcement at the source

    @Test
    void nonAllowlistedAndSecretLookingKeysAreRejectedBeforeAnythingIsStored() {
        AuditFact extra = AuditFact.of("USER_REGISTERED", "SUCCESS", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                .after("status", "ACTIVE", "roles", "USER", "email_verified", false, "favourite_colour", "blue").build();
        AuditFact secret = AuditFact.of("USER_REGISTERED", "SUCCESS", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                .after("status", "ACTIVE", "password_hash", "x").build();
        AuditFact unknownAction = AuditFact.of("NOT_IN_CATALOG", "SUCCESS", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString()).build();
        for (AuditFact bad : List.of(extra, secret, unknownAction)) {
            assertThatThrownBy(() -> tx(() -> recorder.recordInTransaction(bad))).isInstanceOf(AuditRecordingException.class);
        }
        assertThat(count("audit_source_event")).isZero();
        assertThat(count("audit_delivery_state")).isZero();
    }

    @Test
    void correlationIdFromTheRequestContextIsCarriedAndUnsafeValuesAreDropped() {
        MDC.put("correlationId", "req-abc.123");
        UUID a = tx(() -> recorder.recordInTransaction(registered()));
        MDC.put("correlationId", "bad id with spaces & <script>");
        UUID b = tx(() -> recorder.recordInTransaction(registered()));
        assertThat(jdbc.queryForObject("SELECT envelope->>'correlationId' FROM audit_source_event WHERE event_id = ?", String.class, a)).isEqualTo("req-abc.123");
        assertThat(jdbc.queryForObject("SELECT envelope->'correlationId' = 'null'::jsonb FROM audit_source_event WHERE event_id = ?", Boolean.class, b)).isTrue();
    }

    @Test
    void storedEnvelopeVerifiesAgainstTheSharedContractAndCarriesTheStableActorId() {
        UUID account = UUID.randomUUID();
        UUID id = tx(() -> recorder.recordInTransaction(AuditFact.of("EMAIL_VERIFIED", "SUCCESS", AuditActor.user(account, List.of("USER"), "UID_CLAIM"), "USER", account.toString())
                .after("email_verified", true).build()));
        String envelope = jdbc.queryForObject("SELECT envelope::text FROM audit_source_event WHERE event_id = ?", String.class, id);
        assertThat(envelope).contains(account.toString());
        // jsonb re-orders keys, so verify the canonical form the relay will publish: the verifier canonicalises before comparing
        EnvelopeVerifier.defaultVerifier(32768).verify(envelope);
    }

    // ---------------------------------------------------------------- relay

    private AuditRelay relay(AuditEventSender sender, Duration lease, SimpleMeterRegistry meters) {
        return new AuditRelay(jdbc, tm, sender, "audit.events.identity.v1", 10, lease, Duration.ofSeconds(1), Duration.ofSeconds(300), meters);
    }

    private void seed(int n) {
        for (int i = 0; i < n; i++) {
            tx(() -> recorder.recordInTransaction(registered()));
        }
    }

    @Test
    void relayPublishesEveryEventExactlyOnceWithoutLeaseExpiryAcrossConcurrentWorkers() throws Exception {
        seed(120);
        ConcurrentHashMap<String, AtomicInteger> sent = new ConcurrentHashMap<>();
        AuditEventSender sender = (topic, key, value) -> sent.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int w = 0; w < 4; w++) {
            String name = "worker-" + w;
            futures.add(pool.submit(() -> {
                AuditRelay relay = relay(sender, Duration.ofSeconds(60), meters);
                int total = 0;
                int n;
                while ((n = relay.runOnce(name)) > 0) {
                    total += n;
                }
                return total;
            }));
        }
        int published = 0;
        for (Future<Integer> f : futures) {
            published += f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertThat(published).isEqualTo(120);
        assertThat(sent).hasSize(120);
        assertThat(sent.values()).allSatisfy(c -> assertThat(c.get()).as("each event sent once when no lease expired").isEqualTo(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PUBLISHED'", Long.class)).isEqualTo(120);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE claim_token IS NOT NULL OR lease_expires_at IS NOT NULL", Long.class)).isZero();
    }

    @Test
    void sendHappensWithoutAnyHeldConnectionOrOpenTransaction() {
        seed(3);
        AtomicInteger checks = new AtomicInteger();
        AuditEventSender sender = (topic, key, value) -> {
            assertThat(ds.getHikariPoolMXBean().getActiveConnections()).as("no pooled connection held during Kafka I/O").isZero();
            long idleInTx = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND state LIKE 'idle in transaction%'", Long.class);
            assertThat(idleInTx).as("no open transaction / row lock during Kafka I/O").isZero();
            checks.incrementAndGet();
        };
        assertThat(relay(sender, Duration.ofSeconds(60), new SimpleMeterRegistry()).runOnce("w")).isEqualTo(3);
        assertThat(checks.get()).isEqualTo(3);
    }

    @Test
    void relayRefusesToRunInsideATransaction() {
        AuditRelay relay = relay((t, k, v) -> { }, Duration.ofSeconds(60), new SimpleMeterRegistry());
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> relay.runOnce("w"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void publicationFailureKeepsTheEventPendingWithBackoffAndNothingIsLost() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        boolean[] brokerUp = {false};
        List<String> published = new ArrayList<>();
        AuditEventSender sender = (topic, key, value) -> {
            if (!brokerUp[0]) {
                throw new java.util.concurrent.TimeoutException("broker unavailable");
            }
            published.add(new com.fasterxml.jackson.databind.ObjectMapper().readTree(value).path("eventId").asText());
        };
        AuditRelay relay = relay(sender, Duration.ofSeconds(60), meters);
        assertThat(relay.runOnce("w")).isZero();
        var row = jdbc.queryForMap("SELECT status, attempts, last_error, claim_token, (next_attempt_at > now()) AS delayed FROM audit_delivery_state WHERE event_id = ?", id);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).isEqualTo("TimeoutException");
        assertThat(row.get("claim_token")).isNull();
        assertThat(row.get("delayed")).isEqualTo(true);
        assertThat(relay.runOnce("w")).as("not retried before its backoff elapsed").isZero();
        assertThat(jdbc.queryForObject("SELECT attempts FROM audit_delivery_state WHERE event_id = ?", Integer.class, id)).isEqualTo(1);

        // backoff doubles: 1 s after the first failure, 2 s after the second
        jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE event_id = ?", id);
        assertThat(relay.runOnce("w")).isZero();
        Double delay = jdbc.queryForObject("SELECT extract(epoch FROM next_attempt_at - updated_at) FROM audit_delivery_state WHERE event_id = ?", Double.class, id);
        assertThat(delay).isBetween(1.5, 2.5);
        assertThat(jdbc.queryForObject("SELECT attempts FROM audit_delivery_state WHERE event_id = ?", Integer.class, id)).isEqualTo(2);

        brokerUp[0] = true;
        jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE event_id = ?", id);
        assertThat(relay.runOnce("w")).isEqualTo(1);
        assertThat(published).containsExactly(id.toString());
        assertThat(jdbc.queryForObject("SELECT status FROM audit_delivery_state WHERE event_id = ?", String.class, id)).isEqualTo("PUBLISHED");
        assertThat(meters.get("audit_relay_publish_failures_total").counter().count()).isEqualTo(2.0);
    }

    @Test
    void backoffIsCappedAtTheConfiguredMaximum() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        AuditRelay relay = new AuditRelay(jdbc, tm, (t, k, v) -> { throw new java.io.IOException("down"); }, "t", 10, Duration.ofSeconds(60),
                Duration.ofSeconds(1), Duration.ofSeconds(5), new SimpleMeterRegistry());
        for (int i = 0; i < 6; i++) {
            jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE event_id = ?", id);
            relay.runOnce("w");
        }
        Double delay = jdbc.queryForObject("SELECT extract(epoch FROM next_attempt_at - updated_at) FROM audit_delivery_state WHERE event_id = ?", Double.class, id);
        assertThat(delay).isBetween(4.5, 5.5);
    }

    @Test
    void expiredLeaseIsReclaimedAndTheStaleWorkersAcknowledgementIsFencedOff() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        AuditRelay relay = relay((t, k, v) -> { }, Duration.ofSeconds(60), meters);

        List<AuditRelay.Claimed> a = relay.claim("worker-A");
        assertThat(a).hasSize(1);
        assertThat(relay.claim("worker-B")).as("a live lease is not stolen").isEmpty();

        jdbc.update("UPDATE audit_delivery_state SET lease_expires_at = now() - interval '1 second' WHERE event_id = ?", id); // worker A stalls
        List<AuditRelay.Claimed> b = relay.claim("worker-B");
        assertThat(b).hasSize(1);
        assertThat(b.get(0).claimToken()).isNotEqualTo(a.get(0).claimToken());
        assertThat(b.get(0).attempts()).isEqualTo(2);

        assertThat(relay.acknowledge(a.get(0))).as("stale token must not acknowledge").isFalse();
        assertThat(relay.fail(a.get(0), "Stale")).as("stale token must not fail the new claim either").isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM audit_delivery_state WHERE event_id = ?", String.class, id)).isEqualTo("CLAIMED");
        assertThat(meters.get("audit_ledger_ack_lost_total").counter().count()).isEqualTo(1.0);

        assertThat(relay.acknowledge(b.get(0))).isTrue();
        assertThat(relay.acknowledge(b.get(0))).as("second ack of the same claim is a no-op").isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM audit_delivery_state WHERE event_id = ?", String.class, id)).isEqualTo("PUBLISHED");
    }

    @Test
    void publishedEnvelopeIsTheStoredOneAndVerifies() {
        UUID id = tx(() -> recorder.recordInTransaction(registered()));
        List<String> values = new ArrayList<>();
        relay((t, k, v) -> {
            assertThat(k).isEqualTo(com.ticketing.audit.contract.PartitionKeys.ofEnvelope(v)).startsWith("USER|");
            values.add(v);
        }, Duration.ofSeconds(60), new SimpleMeterRegistry()).runOnce("w");
        assertThat(values).hasSize(1);
        EnvelopeVerifier.defaultVerifier(32768).verify(values.get(0));
    }

    @Test
    void relayDistinctEventsAreNeverClaimedTwiceInOnePassSet() {
        seed(30);
        AuditRelay relay = relay((t, k, v) -> { }, Duration.ofSeconds(60), new SimpleMeterRegistry());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            relay.claim("w" + i).forEach(c -> assertThat(seen.add(c.eventId())).as("event claimed twice while leased").isTrue());
        }
        assertThat(seen).hasSize(30);
    }

    // ----------------------------------------------------------------

    private static <T> T tx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(tm).execute(s -> work.get());
    }

    private static void tx(Runnable work) {
        new TransactionTemplate(tm).executeWithoutResult(s -> work.run());
    }
}
