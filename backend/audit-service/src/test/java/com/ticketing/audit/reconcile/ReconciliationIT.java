package com.ticketing.audit.reconcile;

import com.ticketing.audit.ingest.IngestFixtures;
import com.ticketing.audit.ingest.IngestionProcessor;
import com.ticketing.audit.persistence.AuditPostgresSupportAccess;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WP12-07 on real PostgreSQL as the least-privileged runtime role: the production Reconciler and ReplayService (real repository, real
 * ingestion processor) against a source with the real manifest semantics. Page size 3 puts boundaries inside small data sets.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ReconciliationIT {
    static final String ID = "identity-service";
    static final String TK = "ticketing-platform";
    static final AtomicLong seq = new AtomicLong(700_000);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupportAccess.register(r);
    }

    @Autowired ReconciliationRepository repo;
    @Autowired IngestionProcessor processor;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.ticketing.audit.persistence.LeaseRepository leases;

    final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2030-01-01T00:00:00Z"));
    final Clock clock = new Clock() {
        public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId z) { return this; }
        public Instant instant() { return now.get(); }
    };
    ReconciliationProperties props;
    FakeSource source;
    Reconciler reconciler;
    ReplayService replay;

    @BeforeEach
    void setUp() throws Exception {
        props = new ReconciliationProperties();
        props.setPageSize(3);
        source = new FakeSource();
        // earlier tests leave (immutable) central rows behind: the source under test starts as a faithful mirror of them
        for (var r : jdbc.queryForList("SELECT event_id, fingerprint FROM audit_events WHERE source_service = ?", ID)) {
            String id = r.get("event_id").toString();
            source.rows.put(id, new FakeSource.Row("{\"eventId\":\"" + id + "\"}", ((String) r.get("fingerprint")).trim(), "PUBLISHED", now.get().minus(Duration.ofDays(1))));
        }
        reconciler = new Reconciler(Map.of(ID, source), repo, props, new SimpleMeterRegistry(), clock, leases);
        replay = new ReplayService(Map.of(ID, source), repo, processor, props, new SimpleMeterRegistry(), clock, leases);
        now.updateAndGet(i -> i.plusSeconds(3600));
    }

    private UUID centralAndSource(boolean inCentral, String status, Duration publishedAgo) throws Exception {
        UUID id = UUID.randomUUID();
        String env = IngestFixtures.role(id, seq.incrementAndGet());
        if (inCentral) {
            assertThat(processor.process("audit.events.identity.v1", 0, seq.get(), null, env)).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        }
        source.put(id.toString(), env, status, publishedAgo == null ? null : now.get().minus(publishedAgo));
        return id;
    }

    private long open(UUID id, String kind) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE event_id = ? AND kind = ? AND closed_at IS NULL", Long.class, id, kind);
    }

    private long any(UUID id, String kind) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE event_id = ? AND kind = ?", Long.class, id, kind);
    }

    @Test
    void matchingSetsCompleteWithAVerifiedCheckpointAndNoItems() throws Exception {
        for (int i = 0; i < 7; i++) { // 7 events over pages of 3: boundary inside the data
            centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
        }
        var r = reconciler.reconcile(ID);
        assertThat(r.status()).isEqualTo("COMPLETED");
        assertThat(r.discrepancies()).isZero();
        assertThat(r.matched()).isEqualTo(r.sourceCount()).isGreaterThanOrEqualTo(7);
        assertThat(source.manifestCalls.get()).isGreaterThanOrEqualTo(3);
        var cp = jdbc.queryForMap("SELECT * FROM audit_source_checkpoints WHERE source_service = ?", ID);
        assertThat(cp.get("last_complete_run_id")).isEqualTo(r.runId());
        assertThat(((Number) cp.get("source_event_count")).longValue()).isEqualTo(r.sourceCount());
    }

    @Test
    void everyPageSizeBoundaryIsComparedExactly() throws Exception {
        for (int extra : new int[] {0, 1, 2, 3, 4, 5, 6}) { // sizes around 1, 2 pages exactly and the remainder
            UUID missing = centralAndSource(false, "PUBLISHED", Duration.ofHours(2));
            for (int i = 0; i < extra; i++) {
                centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
            }
            reconciler.reconcile(ID);
            assertThat(open(missing, "MISSING_IN_CENTRAL")).as("extra=" + extra).isEqualTo(1);
            source.rows.remove(missing.toString());
            reconciler.reconcile(ID);
            assertThat(open(missing, "MISSING_IN_CENTRAL")).as("gone from the source: matched or no longer reported, never silently dropped while open").isEqualTo(1);
        }
    }

    @Test
    void classifiesPendingLagMissingInDltAndConflictAndNeverMixesThem() throws Exception {
        UUID pending = centralAndSource(false, "PENDING", null);
        UUID lag = centralAndSource(false, "PUBLISHED", Duration.ofMinutes(2));
        UUID missing = centralAndSource(false, "PUBLISHED", Duration.ofMinutes(30));
        UUID dlt = centralAndSource(false, "PUBLISHED", Duration.ofMinutes(30));
        jdbc.update("INSERT INTO audit_ingestion_failures (kind, event_id, source_service, reason_code) VALUES ('INVALID_SCHEMA', ?, ?, 'TEST')", dlt, ID);
        UUID conflict = centralAndSource(true, "PUBLISHED", Duration.ofMinutes(30));
        source.put(conflict.toString(), IngestFixtures.build("role-changed.json", conflict, seq.incrementAndGet(), m -> m.put("reasonCode", "OTHER")), "PUBLISHED", now.get());

        var r = reconciler.reconcile(ID);
        assertThat(r.status()).isEqualTo("COMPLETED");
        assertThat(open(pending, "NOT_YET_PUBLISHED")).isEqualTo(1);
        assertThat(open(lag, "PUBLISHED_NOT_INGESTED")).isEqualTo(1);
        assertThat(open(missing, "MISSING_IN_CENTRAL")).isEqualTo(1);
        assertThat(open(dlt, "IN_DLT")).isEqualTo(1);
        assertThat(open(dlt, "MISSING_IN_CENTRAL")).isZero();
        assertThat(open(conflict, "CONFLICT")).isEqualTo(1);
        // the conflicting central row is exactly what it was
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, conflict)).isEqualTo(1);

        // the lagging event passes the SLA: still absent -> escalates, and the transient item is superseded, not left dangling
        now.updateAndGet(i -> i.plus(Duration.ofMinutes(20)));
        reconciler.reconcile(ID);
        assertThat(open(lag, "MISSING_IN_CENTRAL")).isEqualTo(1);
        assertThat(open(lag, "PUBLISHED_NOT_INGESTED")).isZero();
        // PENDING at the source stays NOT_YET_PUBLISHED however old: age never turns it into MISSING
        now.updateAndGet(i -> i.plus(Duration.ofDays(30)));
        reconciler.reconcile(ID);
        assertThat(open(pending, "NOT_YET_PUBLISHED")).isEqualTo(1);
        assertThat(open(pending, "MISSING_IN_CENTRAL")).isZero();
    }

    @Test
    void repeatedRunsAreIdempotentAndItemsCloseOnlyWhenTheEventIsLaterMatched() throws Exception {
        UUID late = centralAndSource(false, "PUBLISHED", Duration.ofHours(1));
        reconciler.reconcile(ID);
        reconciler.reconcile(ID);
        reconciler.reconcile(ID);
        assertThat(any(late, "MISSING_IN_CENTRAL")).as("one open item, however many runs").isEqualTo(1);
        // now the event arrives normally (late delivery): the next run closes the item because it matched, and for no other reason
        assertThat(processor.process("audit.events.identity.v1", 0, 1, null, source.rows.get(late.toString()).envelope())).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        reconciler.reconcile(ID);
        assertThat(open(late, "MISSING_IN_CENTRAL")).isZero();
        assertThat(any(late, "MISSING_IN_CENTRAL")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT detail FROM audit_reconciliation_items WHERE event_id = ?", String.class, late)).isEqualTo("MATCHED");
    }

    @Test
    void anEventCommittedAtTheSourceMidRunBehindTheCursorIsFoundByTheNextRun() throws Exception {
        for (int i = 0; i < 6; i++) {
            centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
        }
        UUID lateId = new UUID(0L, 1L); // sorts before every cursor position: an id-ordered cursor has already passed it
        String env = IngestFixtures.role(lateId, seq.incrementAndGet());
        source.afterPage = () -> {
            try {
                source.put(lateId.toString(), env, "PUBLISHED", now.get().minus(Duration.ofHours(3)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            source.afterPage = () -> { };
        };
        var first = reconciler.reconcile(ID);
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(open(lateId, "MISSING_IN_CENTRAL")).as("not visible to a run that already passed its position").isZero();
        reconciler.reconcile(ID);
        assertThat(open(lateId, "MISSING_IN_CENTRAL")).as("recomputed difference finds it; no max-sequence/timestamp watermark can hide it").isEqualTo(1);
    }

    @Test
    void centralEventsTheSourceDoesNotHaveAreReportedAsOrphansAndNeverDeletedOrOverwritten() throws Exception {
        UUID orphan = centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
        source.rows.remove(orphan.toString());
        UUID raced = centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
        String racedEnv = source.rows.remove(raced.toString()).envelope();
        // the raced event "appears" at the source after the page was read: the point lookup finds it, so it is NOT an orphan
        source.afterPage = () -> {
            try {
                source.put(raced.toString(), racedEnv, "PUBLISHED", now.get());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        var r = reconciler.reconcile(ID);
        assertThat(r.status()).isEqualTo("COMPLETED");
        assertThat(open(orphan, "ORPHAN_IN_CENTRAL")).isEqualTo(1);
        assertThat(open(raced, "ORPHAN_IN_CENTRAL")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id IN (?, ?)", Long.class, orphan, raced)).isEqualTo(2);
    }

    @Test
    void sourceFailureMidRunEndsSourceUnavailableKeepsEarlierFindingsAndDerivesNothingForUnreadPages() throws Exception {
        for (int i = 0; i < 7; i++) {
            centralAndSource(true, "PUBLISHED", Duration.ofHours(2)); // enough rows that the 2nd page exists
        }
        UUID missingEarly = new UUID(0L, 2L);
        String env = IngestFixtures.role(missingEarly, seq.incrementAndGet());
        source.put(missingEarly.toString(), env, "PUBLISHED", now.get().minus(Duration.ofHours(3)));
        UUID unreadMissing = new UUID(-1L, -1L); // sorts last: on the page that cannot be read
        source.put(unreadMissing.toString(), IngestFixtures.role(unreadMissing, seq.incrementAndGet()), "PUBLISHED", now.get().minus(Duration.ofHours(3)));
        long before = jdbc.queryForObject("SELECT count(*) FROM audit_source_checkpoints WHERE source_service = ?", Long.class, ID);
        var okRun = reconciler.reconcile(ID);
        assertThat(okRun.status()).isEqualTo("COMPLETED");
        String cpRun = jdbc.queryForObject("SELECT last_complete_run_id::text FROM audit_source_checkpoints WHERE source_service = ?", String.class, ID);

        source.rows.remove(unreadMissing.toString());
        UUID unread2 = new UUID(-1L, -2L);
        source.put(unread2.toString(), IngestFixtures.role(unread2, seq.incrementAndGet()), "PUBLISHED", now.get().minus(Duration.ofHours(3)));
        source.manifestCalls.set(0);
        source.failOnManifestCall = 2;
        var bad = reconciler.reconcile(ID);
        assertThat(bad.status()).isEqualTo("SOURCE_UNAVAILABLE");
        assertThat(bad.reason()).isEqualTo("SOURCE_UNREACHABLE");
        assertThat(open(missingEarly, "MISSING_IN_CENTRAL")).as("finding on the page that WAS read is kept").isEqualTo(1);
        assertThat(any(unread2, "MISSING_IN_CENTRAL")).as("no verdict for a page that could not be read").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE run_id = ? AND kind = 'SOURCE_UNAVAILABLE' AND event_id IS NULL", Long.class, bad.runId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_complete_run_id::text FROM audit_source_checkpoints WHERE source_service = ?", String.class, ID)).as("checkpoint not advanced").isEqualTo(cpRun);
        assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, bad.runId())).isEqualTo("SOURCE_UNAVAILABLE");

        source.failOnManifestCall = -1;
        source.credentialRejected = true;
        var cred = reconciler.reconcile(ID);
        assertThat(cred.status()).isEqualTo("SOURCE_UNAVAILABLE");
        assertThat(cred.reason()).isEqualTo("SOURCE_CREDENTIAL_REJECTED");
        assertThat(before).isGreaterThanOrEqualTo(0);
        // the source is back: a COMPLETED run resolves the run-level unavailability items, so they do not count as open discrepancies forever
        source.credentialRejected = false;
        assertThat(reconciler.reconcile(ID).status()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE source_service = ? AND kind = 'SOURCE_UNAVAILABLE' AND closed_at IS NULL", Long.class, ID)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE run_id = ? AND kind = 'SOURCE_UNAVAILABLE' AND detail = 'RECOVERED'", Long.class, bad.runId())).isEqualTo(1);
    }

    @Test
    void anInterruptedRunIsClosedAsFailedAndTheNextRunCompletesNormally() throws Exception {
        UUID stale = UUID.randomUUID();
        jdbc.update("INSERT INTO audit_reconciliation_runs (run_id, source_service, status, started_at) VALUES (?, ?, 'RUNNING', ?)", stale, ID,
                java.sql.Timestamp.from(now.get().minus(Duration.ofHours(5))));
        var r = reconciler.reconcile(ID);
        assertThat(r.status()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, stale)).isEqualTo("FAILED");
    }

    @Test
    void replayCopiesTheMissingEventWithItsOriginalIdentityIsIdempotentAndNeverTouchesConflicts() throws Exception {
        UUID missing = centralAndSource(false, "PUBLISHED", Duration.ofHours(2));
        UUID gone = centralAndSource(false, "PUBLISHED", Duration.ofHours(2));
        reconciler.reconcile(ID);
        String srcEnvelope = source.rows.get(missing.toString()).envelope();
        source.rows.remove(gone.toString()); // vanishes from the source before replay: nothing may be synthesized for it

        var first = replay.replayMissing(ID);
        assertThat(first.outcomes()).containsEntry("INSERTED", 1); // other open items left by sibling tests are unrecoverable here: the source has no such event
        assertThat(first.outcomes().get("UNRECOVERABLE")).isGreaterThanOrEqualTo(1);
        var stored = jdbc.queryForMap("SELECT fingerprint, occurred_at, kafka_topic, kafka_offset FROM audit_events WHERE event_id = ?", missing);
        assertThat(((String) stored.get("fingerprint")).trim()).isEqualTo(source.rows.get(missing.toString()).fingerprint());
        assertThat(((java.sql.Timestamp) stored.get("occurred_at")).toInstant()).isEqualTo(Instant.parse(new com.fasterxml.jackson.databind.ObjectMapper().readTree(srcEnvelope).path("occurredAt").asText()));
        assertThat(stored.get("kafka_topic")).as("a replayed row has no Kafka position").isNull();
        assertThat(open(missing, "MISSING_IN_CENTRAL")).isZero();
        assertThat(jdbc.queryForObject("SELECT detail FROM audit_reconciliation_items WHERE event_id = ? AND kind = 'MISSING_IN_CENTRAL'", String.class, missing)).isEqualTo("REPLAYED");
        assertThat(open(gone, "MISSING_IN_CENTRAL")).as("unrecoverable stays open and is never deleted").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT detail FROM audit_reconciliation_items WHERE event_id = ? AND closed_at IS NULL", String.class, gone)).isEqualTo("UNRECOVERABLE_SOURCE_HAS_NO_SUCH_EVENT");

        // repeating the replay changes nothing
        long events = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);
        var second = replay.replayMissing(ID);
        assertThat(second.outcomes()).doesNotContainKey("INSERTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).isEqualTo(events);
        // the next reconciliation of the replayed event is a plain match
        reconciler.reconcile(ID);
        assertThat(open(missing, "MISSING_IN_CENTRAL")).isZero();
        assertThat(open(missing, "CONFLICT")).isZero();
    }

    @Test
    void replayOfAnEnvelopeThatDiffersFromTheStoredOneIsAConflictPreservedAndAWrongSourceIsRejected() throws Exception {
        UUID id = centralAndSource(true, "PUBLISHED", Duration.ofHours(2));
        String storedFp = jdbc.queryForObject("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, id).trim();
        String different = IngestFixtures.build("role-changed.json", id, seq.incrementAndGet(), m -> m.put("reasonCode", "TAMPERED"));
        assertThat(processor.processReplay(ID, different)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(jdbc.queryForObject("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, id).trim()).isEqualTo(storedFp);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE event_id = ? AND kind = 'INTEGRITY_CONFLICT'", Long.class, id)).isEqualTo(1);
        // an identity envelope replayed as if it came from ticketing is a source mismatch, stored nowhere
        UUID other = UUID.randomUUID();
        String idEnv = IngestFixtures.role(other, seq.incrementAndGet());
        assertThat(processor.processReplay(TK, idEnv)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, other)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE event_id = ? AND kind = 'SOURCE_MISMATCH'", Long.class, other)).isEqualTo(1);
        // garbage is quarantined too, without throwing
        assertThat(processor.processReplay(ID, "{not json")).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
    }

    @Test
    void runtimeRoleCannotDeleteOrRewriteReconciliationEvidence() {
        List<String> forbidden = List.of("DELETE FROM audit_reconciliation_items", "UPDATE audit_reconciliation_items SET kind = 'CONFLICT'",
                "UPDATE audit_reconciliation_items SET opened_at = now()", "DELETE FROM audit_reconciliation_runs");
        for (String sql : forbidden) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(sql)).as(sql).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
    }

    // ------------------------------------------------------------------ WP12-09: multi-instance coordination (PostgreSQL leases)

    private Reconciler instance() {
        return new Reconciler(Map.of(ID, source), repo, props, new SimpleMeterRegistry(), clock, leases);
    }

    private void blockInsideTheFirstPage(java.util.concurrent.CountDownLatch inside, java.util.concurrent.CountDownLatch proceed) {
        var first = new java.util.concurrent.atomic.AtomicBoolean(true);
        source.afterPage = () -> {
            if (first.compareAndSet(true, false)) {
                inside.countDown();
                try {
                    proceed.await(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
    }

    private void manyEvents(int n) throws Exception {
        for (int i = 0; i < n; i++) {
            centralAndSource(true, "PUBLISHED", Duration.ofDays(1));
        }
    }

    @Test
    void aSecondInstanceNeverReconcilesTheSameSourceWhileTheFirstHoldsTheLease() throws Exception {
        manyEvents(8); // several pages (page size 3) so the first run is mid-flight while the second tries
        var inside = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        blockInsideTheFirstPage(inside, proceed);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var a = pool.submit(() -> instance().reconcile(ID));
            assertThat(inside.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var b = instance().reconcile(ID); // a different instance object: only the database can exclude it
            assertThat(b.status()).isEqualTo("SKIPPED_ALREADY_RUNNING");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_runs WHERE source_service = ? AND status = 'RUNNING'", Long.class, ID)).isEqualTo(1);
            proceed.countDown();
            assertThat(a.get(30, java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo("COMPLETED");
        } finally {
            proceed.countDown();
            pool.shutdownNow();
            source.afterPage = () -> { };
        }
        assertThat(instance().reconcile(ID).status()).as("the lease was released: the next run starts").isEqualTo("COMPLETED");
    }

    @Test
    void aStaleOwnerThatLostItsLeaseWritesNothingMoreAndTheNewOwnerRecoversTheOrphanedRun() throws Exception {
        manyEvents(8);
        var inside = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        blockInsideTheFirstPage(inside, proceed);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var a = pool.submit(() -> instance().reconcile(ID));
            assertThat(inside.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            UUID staleRun = jdbc.queryForObject("SELECT run_id FROM audit_reconciliation_runs WHERE source_service = ? AND status = 'RUNNING'", UUID.class, ID);
            long fenceBefore = jdbc.queryForObject("SELECT fence FROM audit_leases WHERE scope = ?", Long.class, "reconcile:" + ID);
            // the owner is paused (long GC, frozen container): its lease expires while it is still "running"
            jdbc.update("UPDATE audit_leases SET lease_until = clock_timestamp() - interval '1 second' WHERE scope = ?", "reconcile:" + ID);
            FakeSource mirror = new FakeSource(); // the new owner is another instance with its own connection to the same source (the paused one holds this object's monitor)
            mirror.rows.putAll(source.rows);
            var b = new Reconciler(Map.of(ID, mirror), repo, props, new SimpleMeterRegistry(), clock, leases).reconcile(ID);
            assertThat(b.status()).isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject("SELECT fence FROM audit_leases WHERE scope = ?", Long.class, "reconcile:" + ID)).isGreaterThan(fenceBefore);
            assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, staleRun)).as("orphaned run closed by the new owner").isEqualTo("FAILED");
            proceed.countDown(); // the stale owner wakes up
            var stale = a.get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(stale.status()).isEqualTo("LEASE_LOST");
            assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, staleRun)).as("a stale worker cannot resurrect or finish its run").isEqualTo("FAILED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_runs WHERE source_service = ? AND status = 'RUNNING'", Long.class, ID)).isZero();
        } finally {
            proceed.countDown();
            pool.shutdownNow();
            source.afterPage = () -> { };
        }
    }

    @Test
    void aCrashedOwnersLeaseBlocksOthersOnlyUntilItExpiresThenTheRunIsRecovered() throws Exception {
        UUID orphan = UUID.randomUUID();
        jdbc.update("INSERT INTO audit_reconciliation_runs (run_id, source_service, status, started_at) VALUES (?, ?, 'RUNNING', now())", orphan, ID);
        jdbc.update("""
                INSERT INTO audit_leases (scope, owner, fence, acquired_at, lease_until) VALUES (?, 'crashed-instance/dead', 1, clock_timestamp(), clock_timestamp() + interval '2 seconds')
                ON CONFLICT (scope) DO UPDATE SET owner = EXCLUDED.owner, fence = audit_leases.fence + 1, acquired_at = EXCLUDED.acquired_at, lease_until = EXCLUDED.lease_until""", "reconcile:" + ID);
        assertThat(instance().reconcile(ID).status()).as("the dead owner's lease is still valid").isEqualTo("SKIPPED_ALREADY_RUNNING");
        assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, orphan)).isEqualTo("RUNNING");
        Thread.sleep(2300);
        assertThat(instance().reconcile(ID).status()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, orphan)).isEqualTo("FAILED");
    }

    @Test
    void leasesAreExclusiveFencedRenewableAndReleasable() {
        String scope = "test:" + UUID.randomUUID();
        var l1 = leases.tryAcquire(scope, Duration.ofSeconds(30)).orElseThrow();
        assertThat(leases.tryAcquire(scope, Duration.ofSeconds(30))).isEmpty();
        assertThat(leases.renew(l1, Duration.ofSeconds(30))).isTrue();
        leases.release(l1);
        assertThat(leases.renew(l1, Duration.ofSeconds(30))).as("a released lease cannot be renewed").isFalse();
        var l2 = leases.tryAcquire(scope, Duration.ofSeconds(30)).orElseThrow();
        assertThat(l2.fence()).isGreaterThan(l1.fence());
        assertThat(leases.renew(l1, Duration.ofSeconds(30))).as("a stale holder is refused").isFalse();
        UUID run = repo.startRun(ID, Instant.now());
        assertThat(repo.finishRunGuarded(run, "COMPLETED", Instant.now(), 0, 0, 0, l1)).as("stale worker cannot finish").isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM audit_reconciliation_runs WHERE run_id = ?", String.class, run)).isEqualTo("RUNNING");
        assertThat(repo.finishRunGuarded(run, "COMPLETED", Instant.now(), 0, 0, 0, l2)).isTrue();
        leases.release(l2);
        repo.failOrphanedRuns(ID, Instant.now());
    }

    @Test
    void anOperatorReplayAndTheAutomaticReplayExcludeEachOtherAcrossInstances() throws Exception {
        var held = leases.tryAcquire("replay", Duration.ofSeconds(60));
        if (held.isEmpty()) {
            jdbc.update("UPDATE audit_leases SET lease_until = clock_timestamp() - interval '1 second' WHERE scope = 'replay'");
            held = leases.tryAcquire("replay", Duration.ofSeconds(60));
        }
        try {
            assertThat(held).isPresent();
            assertThatThrownBy(() -> replay.replayEvents(List.of(UUID.randomUUID()))).isInstanceOf(ReplayService.ReplayBusyException.class);
            assertThat(replay.replayMissing(ID).attempted()).as("the automatic replay skips while another replay runs").isZero();
        } finally {
            leases.release(held.get());
        }
        assertThat(replay.replayEvents(List.of(UUID.randomUUID()))).hasSize(1);
    }
}
