package com.ticketing.audit.reconcile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.ingest.IngestionProcessor;
import io.micrometer.core.instrument.MeterRegistry;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * WP12-07 replay of events that reconciliation proved MISSING_IN_CENTRAL. The stored envelope is fetched from the source's point endpoint and
 * handed to the standard ingestion pipeline ({@link IngestionProcessor#processReplay}): same schema/allowlist/fingerprint/source-identity
 * verification and the same idempotent insert as Kafka delivery. The event id, fingerprint and occurrence time are the source's own; nothing
 * is synthesized (a source that has no such event yields UNRECOVERABLE and the item stays open). A differing existing record is a conflict that
 * is preserved, never overwritten. Replay only copies an audit record; it can never repeat a business mutation or an admission decision.
 */
public class ReplayService {
    private static final ObjectMapper JSON = new ObjectMapper();

    public record ReplayResult(int attempted, Map<String, Integer> outcomes) {
    }

    private final Map<String, SourceClient> clients;
    private final ReconciliationRepository repo;
    private final IngestionProcessor processor;
    private final ReconciliationProperties props;
    private final MeterRegistry meters;
    private final Clock clock;
    private final com.ticketing.audit.persistence.LeaseRepository leases;

    public ReplayService(Map<String, SourceClient> clients, ReconciliationRepository repo, IngestionProcessor processor,
                         ReconciliationProperties props, MeterRegistry meters, Clock clock,
                         com.ticketing.audit.persistence.LeaseRepository leases) {
        this.clients = clients;
        this.repo = repo;
        this.processor = processor;
        this.props = props;
        this.meters = meters;
        this.clock = clock;
        this.leases = leases;
    }

    /** Another replay (on any instance) holds the replay lease. */
    public static class ReplayBusyException extends RuntimeException {
        public ReplayBusyException() {
            super("replay already running", null, false, false);
        }
    }

    private static final java.time.Duration REPLAY_LEASE = java.time.Duration.ofMinutes(5);

    public ReplayResult replayMissing(String source) {
        SourceClient client = clients.get(source);
        if (client == null) {
            throw new IllegalArgumentException("unknown source " + source);
        }
        Map<String, Integer> outcomes = new TreeMap<>();
        java.util.Optional<com.ticketing.audit.persistence.LeaseRepository.Lease> lease = leases.tryAcquire("replay", REPLAY_LEASE);
        if (lease.isEmpty()) {
            return new ReplayResult(0, outcomes); // an operator replay or another instance is replaying; the items stay open for the next run
        }
        try {
            return replayMissing(source, client, outcomes, lease.get());
        } finally {
            leases.release(lease.get());
        }
    }

    private ReplayResult replayMissing(String source, SourceClient client, Map<String, Integer> outcomes, com.ticketing.audit.persistence.LeaseRepository.Lease lease) {
        List<ReconciliationRepository.OpenItem> items = repo.openItems(source, "MISSING_IN_CENTRAL", props.getMaxReplayPerRun());
        for (ReconciliationRepository.OpenItem item : items) {
            if (!leases.renew(lease, REPLAY_LEASE)) {
                break; // lease lost: a stale worker must not continue
            }
            String outcome = replayOne(source, client, item);
            outcomes.merge(outcome, 1, Integer::sum);
            meters.counter("audit_replay_total", "source", source, "outcome", outcome).increment();
            if ("SOURCE_UNAVAILABLE".equals(outcome)) {
                break; // do not hammer an unreachable source; the remaining items stay open for the next run
            }
        }
        return new ReplayResult(items.size(), outcomes);
    }

    /**
     * Operator-requested replay (WP12-08). Only events with an OPEN MISSING_IN_CENTRAL item are eligible; anything else is reported NOT_ELIGIBLE and
     * touched in no way. Each eligible event goes through the same single-event path as the automatic replay.
     */
    public Map<String, String> replayEvents(List<java.util.UUID> eventIds) {
        com.ticketing.audit.persistence.LeaseRepository.Lease lease = leases.tryAcquire("replay", REPLAY_LEASE).orElseThrow(ReplayBusyException::new);
        try {
            return replayEvents(eventIds, lease);
        } finally {
            leases.release(lease);
        }
    }

    private Map<String, String> replayEvents(List<java.util.UUID> eventIds, com.ticketing.audit.persistence.LeaseRepository.Lease lease) {
        Map<String, String> results = new java.util.LinkedHashMap<>();
        Map<String, ReconciliationRepository.OpenItem> eligible = new java.util.HashMap<>();
        repo.openMissingFor(eventIds).forEach(i -> eligible.put(i.eventId(), i));
        boolean sourceDown = false;
        for (java.util.UUID id : eventIds) {
            ReconciliationRepository.OpenItem item = eligible.get(id.toString());
            SourceClient client = item == null ? null : clients.get(item.source());
            if (item == null || client == null) {
                results.put(id.toString(), "NOT_ELIGIBLE");
            } else if (sourceDown) {
                results.put(id.toString(), "SKIPPED_SOURCE_UNAVAILABLE");
            } else if (!leases.renew(lease, REPLAY_LEASE)) {
                results.put(id.toString(), "SKIPPED_LEASE_LOST");
            } else {
                String outcome = replayOne(item.source(), client, item);
                results.put(id.toString(), outcome);
                meters.counter("audit_replay_total", "source", item.source(), "outcome", outcome).increment();
                sourceDown = "SOURCE_UNAVAILABLE".equals(outcome);
            }
        }
        return results;
    }

    private String replayOne(String source, SourceClient client, ReconciliationRepository.OpenItem item) {
        Optional<String> envelope;
        try {
            envelope = client.envelope(item.eventId());
        } catch (SourceUnavailableException e) {
            repo.annotate(item.itemId(), "REPLAY_SOURCE_UNAVAILABLE:" + e.reason());
            return "SOURCE_UNAVAILABLE";
        }
        if (envelope.isEmpty()) {
            repo.annotate(item.itemId(), "UNRECOVERABLE_SOURCE_HAS_NO_SUCH_EVENT");
            return "UNRECOVERABLE";
        }
        try {
            String served = JSON.readTree(envelope.get()).path("eventId").asText();
            if (!item.eventId().equalsIgnoreCase(served)) {
                repo.annotate(item.itemId(), "REPLAY_EVENT_ID_MISMATCH");
                return "ID_MISMATCH";
            }
        } catch (Exception e) {
            repo.annotate(item.itemId(), "REPLAY_UNPARSEABLE");
            return "UNPARSEABLE";
        }
        IngestionProcessor.Outcome result = processor.processReplay(source, envelope.get());
        switch (result) {
            case INSERTED -> repo.closeItems(source, item.eventId(), Reconciler.RESOLVED_BY_MATCH, "REPLAYED", clock.instant());
            case DUPLICATE -> repo.closeItems(source, item.eventId(), Reconciler.RESOLVED_BY_MATCH, "ALREADY_PRESENT", clock.instant());
            case QUARANTINED -> repo.annotate(item.itemId(), "REPLAY_QUARANTINED");
        }
        return result.name();
    }
}
