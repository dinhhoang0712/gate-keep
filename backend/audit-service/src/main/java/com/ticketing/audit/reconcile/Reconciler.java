package com.ticketing.audit.reconcile;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.ticketing.audit.persistence.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * WP12-07 reconciliation (doc 28). For one source it walks the source manifest page by page (keyset on event id, never OFFSET) and compares
 * it with the central store by EXACT event id + fingerprint. It never uses MAX(sequence) or MAX(timestamp) as evidence of completeness: a
 * transaction that commits late simply appears in a later run's manifest, because the difference is recomputed from scratch every run.
 * <p>
 * Findings are persisted as items and never closed by age; an item closes only when the event is later matched (or replayed). Nothing in the
 * central store is ever modified or deleted by reconciliation: an orphan is reported, a conflict is reported, both stay as they are.
 * When the source cannot answer the run ends SOURCE_UNAVAILABLE and derives NO per-event verdict for the pages it did not read.
 * The checkpoint is advanced only by a COMPLETED run and is evidence of that run, not a "skip everything before this" watermark.
 */
public class Reconciler {
    private static final Logger log = LoggerFactory.getLogger(Reconciler.class);
    static final List<String> IN_FLIGHT = List.of("NOT_YET_PUBLISHED", "PUBLISHED_NOT_INGESTED");
    static final List<String> RESOLVED_BY_MATCH = List.of("NOT_YET_PUBLISHED", "PUBLISHED_NOT_INGESTED", "IN_DLT", "MISSING_IN_CENTRAL", "ORPHAN_IN_CENTRAL");

    public record RunResult(UUID runId, String source, String status, String reason, long sourceCount, long matched, Map<String, Integer> byKind) {
        public int discrepancies() {
            return byKind.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private final Map<String, SourceClient> clients;
    private final ReconciliationRepository repo;
    private final ReconciliationProperties props;
    private final MeterRegistry meters;
    private final Clock clock;
    private final LeaseRepository leases;
    private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public Reconciler(Map<String, SourceClient> clients, ReconciliationRepository repo, ReconciliationProperties props, MeterRegistry meters, Clock clock, LeaseRepository leases) {
        this.clients = clients;
        this.repo = repo;
        this.props = props;
        this.meters = meters;
        this.clock = clock;
        this.leases = leases;
    }

    public java.util.Set<String> sources() {
        return clients.keySet();
    }

    public RunResult reconcile(String source) {
        SourceClient client = clients.get(source);
        if (client == null) {
            throw new IllegalArgumentException("unknown source " + source);
        }
        ReentrantLock lock = locks.computeIfAbsent(source, s -> new ReentrantLock());
        if (!lock.tryLock()) {
            return new RunResult(null, source, "SKIPPED_ALREADY_RUNNING", null, 0, 0, Map.of());
        }
        try {
            // Cross-instance exclusion: one reconciliation per source at a time, decided by the database. No transaction is held while the run talks to the source.
            java.util.Optional<LeaseRepository.Lease> acquired = leases.tryAcquire("reconcile:" + source, props.getLeaseTtl());
            if (acquired.isEmpty()) {
                meters.counter("audit_reconciliation_runs_total", "source", source, "status", "SKIPPED_LEASE_HELD").increment();
                return new RunResult(null, source, "SKIPPED_ALREADY_RUNNING", null, 0, 0, Map.of());
            }
            LeaseRepository.Lease lease = acquired.get();
            try {
                Instant started = clock.instant();
                int orphaned = repo.failOrphanedRuns(source, started);
                if (orphaned > 0) {
                    log.warn("Reconciliation of {}: marked {} orphaned RUNNING run(s) of a previous owner as FAILED", source, orphaned);
                    meters.counter("audit_reconciliation_orphaned_runs_total", "source", source).increment(orphaned);
                }
                UUID run = repo.startRun(source, started);
                return execute(run, source, client, started, lease);
            } finally {
                leases.release(lease);
            }
        } finally {
            lock.unlock();
        }
    }

    private RunResult execute(UUID run, String source, SourceClient client, Instant started, LeaseRepository.Lease lease) {
        long sourceCount = 0;
        long matched = 0;
        Map<String, Integer> byKind = new TreeMap<>();
        String status = "FAILED";
        String reason = null;
        try {
            String cursor = null;
            boolean last = false;
            while (!last) {
                if (!leases.renew(lease, props.getLeaseTtl())) {
                    throw new LeaseRepository.LeaseLostException(lease.scope());
                }
                SourceClient.Page page = client.manifest(cursor, props.getPageSize());
                String upTo = page.nextAfterEventId();
                last = upTo == null;
                Map<String, String> central = repo.centralRange(source, cursor, upTo);
                Instant now = clock.instant();
                for (SourceClient.Entry e : page.events()) {
                    sourceCount++;
                    String stored = central.remove(e.eventId());
                    if (stored != null && stored.equals(e.fingerprint())) {
                        matched++;
                        repo.closeItems(source, e.eventId(), RESOLVED_BY_MATCH, "MATCHED", now);
                    } else if (stored != null) {
                        raise(run, source, e.eventId(), "CONFLICT", "FINGERPRINT_DIFFERS", byKind, now);
                    } else {
                        classifyAbsent(run, source, e, byKind, now);
                    }
                }
                // Whatever is still in the central range is not in the source's page: an orphan only if the source also says it has no such event.
                for (String id : central.keySet()) {
                    if (client.envelope(id).isEmpty()) {
                        raise(run, source, id, "ORPHAN_IN_CENTRAL", "NOT_IN_SOURCE", byKind, clock.instant());
                    } // else: it committed at the source after this page was read; the next run compares it normally
                }
                cursor = upTo;
            }
            status = "COMPLETED";
        } catch (SourceUnavailableException e) {
            status = "SOURCE_UNAVAILABLE";
            reason = e.reason();
            repo.openRunLevelItem(run, source, "SOURCE_UNAVAILABLE", reason, clock.instant());
            log.warn("Reconciliation of {} ended SOURCE_UNAVAILABLE: {}", source, reason);
        } catch (LeaseRepository.LeaseLostException e) {
            status = "LEASE_LOST"; // another instance took over: this stale worker writes nothing more (its run is failed by the new owner)
            reason = "LEASE_LOST";
            log.warn("Reconciliation of {} stopped: lease lost", source);
        } catch (RuntimeException e) {
            reason = e.getClass().getSimpleName();
            log.error("Reconciliation of {} failed: {}", source, reason);
        } finally {
            int discrepancies = byKind.values().stream().mapToInt(Integer::intValue).sum();
            try {
                boolean finished = !"LEASE_LOST".equals(status)
                        && repo.finishRunGuarded(run, status, clock.instant(), sourceCount, matched, discrepancies, lease);
                if (!finished && !"LEASE_LOST".equals(status)) {
                    status = "LEASE_LOST";
                    reason = "LEASE_LOST_AT_FINISH";
                    log.warn("Reconciliation of {} not finished: lease lost before the result could be recorded", source);
                }
                if (finished && "COMPLETED".equals(status)) {
                    repo.closeRunLevelUnavailable(source, clock.instant());
                    repo.writeCheckpoint(source, run, started, sourceCount, repo.centralCount(source), repo.openItemCount(source));
                }
            } catch (RuntimeException e) {
                log.error("Could not finish reconciliation run {}: {}", run, e.getClass().getSimpleName());
            }
            meters.counter("audit_reconciliation_runs_total", "source", source, "status", status).increment();
        }
        return new RunResult(run, source, status, reason, sourceCount, matched, byKind);
    }

    private void classifyAbsent(UUID run, String source, SourceClient.Entry e, Map<String, Integer> byKind, Instant now) {
        if (!"PUBLISHED".equals(e.deliveryStatus())) {
            raise(run, source, e.eventId(), "NOT_YET_PUBLISHED", e.deliveryStatus() == null ? "NO_DELIVERY_STATE" : e.deliveryStatus(), byKind, now);
        } else if (repo.hasOpenFailure(e.eventId())) {
            repo.closeItems(source, e.eventId(), IN_FLIGHT, "SUPERSEDED_BY_IN_DLT", now);
            raise(run, source, e.eventId(), "IN_DLT", "UNRESOLVED_INGESTION_FAILURE", byKind, now);
        } else if (e.publishedAt() != null && Duration.between(e.publishedAt(), now).compareTo(props.getIngestSla()) < 0) {
            raise(run, source, e.eventId(), "PUBLISHED_NOT_INGESTED", "WITHIN_INGEST_SLA", byKind, now);
        } else {
            repo.closeItems(source, e.eventId(), IN_FLIGHT, "SUPERSEDED_BY_MISSING_IN_CENTRAL", now);
            raise(run, source, e.eventId(), "MISSING_IN_CENTRAL", "PUBLISHED_OLDER_THAN_INGEST_SLA", byKind, now);
        }
    }

    private void raise(UUID run, String source, String eventId, String kind, String detail, Map<String, Integer> byKind, Instant now) {
        boolean opened = repo.openItem(run, source, eventId, kind, detail, now);
        byKind.merge(kind, 1, Integer::sum);
        if (opened) {
            meters.counter("audit_reconciliation_discrepancies_total", "source", source, "kind", kind).increment();
        }
    }
}
