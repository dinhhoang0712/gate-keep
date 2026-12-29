package com.ticketing.audit.reconcile;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persistence for reconciliation runs, items and the checkpoint, as the least-privileged runtime role. Items are never deleted. */
@Repository
public class ReconciliationRepository {
    public record OpenItem(long itemId, String eventId, String kind, String source) {
    }

    private final JdbcTemplate jdbc;

    public ReconciliationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID startRun(String source, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO audit_reconciliation_runs (run_id, source_service, status, started_at) VALUES (?,?,'RUNNING',?)", id, source, Timestamp.from(now));
        return id;
    }

    public int failStaleRuns(String source, Instant olderThan, Instant now) {
        return jdbc.update("UPDATE audit_reconciliation_runs SET status = 'FAILED', finished_at = ? WHERE source_service = ? AND status = 'RUNNING' AND started_at < ?",
                Timestamp.from(now), source, Timestamp.from(olderThan));
    }

    /** The lease holder is the only one that may have a live run of this source, so every RUNNING run it finds is an orphan of a crashed or stale owner. */
    public int failOrphanedRuns(String source, Instant now) {
        return jdbc.update("UPDATE audit_reconciliation_runs SET status = 'FAILED', finished_at = ? WHERE source_service = ? AND status = 'RUNNING'", Timestamp.from(now), source);
    }

    /** Finishes the run only while the caller still holds its lease (stale-worker protection). @return false when the lease was lost: nothing was written */
    public boolean finishRunGuarded(UUID run, String status, Instant now, long sourceCount, long matched, int discrepancies, com.ticketing.audit.persistence.LeaseRepository.Lease lease) {
        return jdbc.update("""
                UPDATE audit_reconciliation_runs SET status = ?, finished_at = ?, source_count = ?, matched_count = ?, discrepancy_count = ?
                WHERE run_id = ? AND EXISTS (SELECT 1 FROM audit_leases WHERE scope = ? AND owner = ? AND fence = ? AND lease_until >= clock_timestamp())""",
                status, Timestamp.from(now), sourceCount, matched, discrepancies, run, lease.scope(), lease.owner(), lease.fence()) == 1;
    }

    public void finishRun(UUID run, String status, Instant now, long sourceCount, long matched, int discrepancies) {
        jdbc.update("UPDATE audit_reconciliation_runs SET status = ?, finished_at = ?, source_count = ?, matched_count = ?, discrepancy_count = ? WHERE run_id = ?",
                status, Timestamp.from(now), sourceCount, matched, discrepancies, run);
    }

    /** @return true when a new OPEN item was created; false when the same (source, event, kind) is already open (it stays, with its original run). */
    public boolean openItem(UUID run, String source, String eventId, String kind, String detail, Instant now) {
        return jdbc.update("""
                INSERT INTO audit_reconciliation_items (run_id, source_service, event_id, kind, detail, opened_at) VALUES (?,?,?,?,?,?)
                ON CONFLICT (source_service, event_id, kind) WHERE closed_at IS NULL AND event_id IS NOT NULL DO NOTHING""",
                run, source, eventId == null ? null : UUID.fromString(eventId), kind, detail, Timestamp.from(now)) == 1;
    }

    public void openRunLevelItem(UUID run, String source, String kind, String detail, Instant now) {
        jdbc.update("INSERT INTO audit_reconciliation_items (run_id, source_service, event_id, kind, detail, opened_at) VALUES (?,?,NULL,?,?,?)",
                run, source, kind, detail, Timestamp.from(now));
    }

    /** Closes every open item of the event whose kind is in {@code kinds}: only ever because the event is now matched, replayed or superseded. */
    public int closeItems(String source, String eventId, List<String> kinds, String detail, Instant now) {
        return jdbc.update("UPDATE audit_reconciliation_items SET closed_at = ?, detail = ? WHERE source_service = ? AND event_id = ? AND closed_at IS NULL AND kind = ANY (?::text[])",
                Timestamp.from(now), detail, source, UUID.fromString(eventId), kinds.toArray(new String[0]));
    }

    /** A COMPLETED run proves the source is reachable again: its run-level SOURCE_UNAVAILABLE items (no event id) are resolved by that fact. */
    public int closeRunLevelUnavailable(String source, Instant now) {
        return jdbc.update("UPDATE audit_reconciliation_items SET closed_at = ?, detail = 'RECOVERED' WHERE source_service = ? AND kind = 'SOURCE_UNAVAILABLE' AND event_id IS NULL AND closed_at IS NULL",
                Timestamp.from(now), source);
    }

    public void annotate(long itemId, String detail) {
        jdbc.update("UPDATE audit_reconciliation_items SET detail = ? WHERE item_id = ? AND closed_at IS NULL", detail, itemId);
    }

    public List<OpenItem> openItems(String source, String kind, int limit) {
        return jdbc.query("SELECT item_id, event_id, kind, source_service FROM audit_reconciliation_items WHERE source_service = ? AND kind = ? AND closed_at IS NULL AND event_id IS NOT NULL ORDER BY event_id LIMIT ?",
                (rs, i) -> new OpenItem(rs.getLong(1), rs.getObject(2, UUID.class).toString(), rs.getString(3), rs.getString(4)), source, kind, limit);
    }

    /** Open MISSING_IN_CENTRAL items for the given event ids (the only items replay may act on), any source. */
    public List<OpenItem> openMissingFor(List<UUID> eventIds) {
        return jdbc.query("SELECT item_id, event_id, kind, source_service FROM audit_reconciliation_items WHERE kind = 'MISSING_IN_CENTRAL' AND closed_at IS NULL AND event_id = ANY (?::uuid[])",
                (rs, i) -> new OpenItem(rs.getLong(1), rs.getObject(2, UUID.class).toString(), rs.getString(3), rs.getString(4)),
                (Object) eventIds.toArray(new UUID[0]));
    }

    public long openItemCount(String source) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE source_service = ? AND closed_at IS NULL", Long.class, source);
    }

    /** Central (event_id -> fingerprint) of one source in (after, upTo], ordered by event id exactly as the source orders its manifest. */
    public Map<String, String> centralRange(String source, String after, String upToInclusive) {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("""
                SELECT event_id, fingerprint FROM audit_events
                 WHERE source_service = ? AND (?::uuid IS NULL OR event_id > ?::uuid) AND (?::uuid IS NULL OR event_id <= ?::uuid)
                 ORDER BY event_id""", rs -> {
            out.put(rs.getObject(1, UUID.class).toString(), rs.getString(2).trim());
        }, source, after, after, upToInclusive, upToInclusive);
        return out;
    }

    public long centralCount(String source) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE source_service = ?", Long.class, source);
    }

    /** An unresolved ingestion failure for this event id (quarantined, i.e. in the dead-letter topic) is evidence the event WAS received. */
    public boolean hasOpenFailure(String eventId) {
        return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM audit_ingestion_failures WHERE event_id = ? AND resolved_at IS NULL)", Boolean.class, UUID.fromString(eventId));
    }

    public void writeCheckpoint(String source, UUID run, Instant startedAt, long sourceCount, long centralCount, long openDiscrepancies) {
        jdbc.update("""
                INSERT INTO audit_source_checkpoints (source_service, last_complete_run_id, last_complete_started_at, source_event_count, central_event_count, open_discrepancies, updated_at)
                VALUES (?,?,?,?,?,?, now())
                ON CONFLICT (source_service) DO UPDATE SET last_complete_run_id = EXCLUDED.last_complete_run_id,
                    last_complete_started_at = EXCLUDED.last_complete_started_at, source_event_count = EXCLUDED.source_event_count,
                    central_event_count = EXCLUDED.central_event_count, open_discrepancies = EXCLUDED.open_discrepancies, updated_at = now()""",
                source, run, Timestamp.from(startedAt), sourceCount, centralCount, openDiscrepancies);
    }
}
