package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.checkin.application.port.OfflineSyncPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Class-level @Transactional (BATCH-14, same rule as BATCH-07): JDBC must share the request's connection. Open-in-view pins one per
// request, so an adapter call outside a transaction takes a SECOND connection and 10 concurrent syncs exhaust the pool of 10 (30 s stall, then 500).
@org.springframework.transaction.annotation.Transactional
@Component
@RequiredArgsConstructor
public class OfflineSyncJdbcAdapter implements OfflineSyncPort {

    private final JdbcTemplate jdbc;

    @Override
    public String registerBatch(UUID batchId, UUID designationId, UUID deviceId, String digest, int count, boolean closing, Instant now) {
        jdbc.update("INSERT INTO offline_sync_batches (batch_id, designation_id, device_id, items_digest, item_count, closing, first_received_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (batch_id) DO NOTHING", batchId, designationId, deviceId, digest, count, closing, Timestamp.from(now));
        return jdbc.queryForObject("SELECT items_digest FROM offline_sync_batches WHERE batch_id = ?", String.class, batchId);
    }

    @Override
    public Optional<Observation> findByKey(UUID idempotencyKey) {
        return jdbc.query("SELECT idempotency_key, device_id, offline_seq, request_fingerprint, authoritative_outcome, checkin_record_id FROM offline_observations WHERE idempotency_key = ?",
                (rs, i) -> map(rs), idempotencyKey).stream().findFirst();
    }

    @Override
    public Optional<Observation> findBySeq(UUID designationId, long seq) {
        return jdbc.query("SELECT idempotency_key, device_id, offline_seq, request_fingerprint, authoritative_outcome, checkin_record_id FROM offline_observations WHERE designation_id = ? AND offline_seq = ?",
                (rs, i) -> map(rs), designationId, seq).stream().findFirst();
    }

    private static Observation map(java.sql.ResultSet rs) throws java.sql.SQLException {
        long rec = rs.getLong(6);
        return new Observation(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3), rs.getString(4), rs.getString(5), rs.wasNull() ? null : rec);
    }

    @Override
    public boolean insert(NewObservation o) {
        return jdbc.update("INSERT INTO offline_observations (idempotency_key, designation_id, device_id, event_id, authority_epoch, offline_seq, kind, local_decision, local_reason, "
                        + "request_fingerprint, ticket_id, client_checkin_at, server_received_at, batch_id, authoritative_outcome, checkin_record_id, reconciliation_status, recovered_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                o.idempotencyKey(), o.designationId(), o.deviceId(), o.eventId(), o.epoch(), o.seq(), o.kind(), o.localDecision(), o.localReason(),
                o.fingerprint(), o.ticketId(), Timestamp.from(o.clientCheckinAt()), Timestamp.from(o.serverReceivedAt()), o.batchId(), o.outcome(), o.checkinRecordId(), o.reconciliationStatus(), o.recoveredBy()) == 1;
    }

    @Override
    public List<Long> seqs(UUID designationId) {
        return jdbc.queryForList("SELECT offline_seq FROM offline_observations WHERE designation_id = ? ORDER BY offline_seq", Long.class, designationId);
    }

    @Override
    public Optional<Instant> touch(UUID designationId, Instant now, Instant leaseNotAfter) {
        return jdbc.query("UPDATE offline_designations SET last_contact_at = ?, "
                        + "lease_not_after = CASE WHEN ?::timestamptz IS NULL THEN lease_not_after ELSE GREATEST(COALESCE(lease_not_after, ?::timestamptz), ?::timestamptz) END "
                        + "WHERE designation_id = ? RETURNING lease_not_after",
                (rs, i) -> Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant),
                Timestamp.from(now), ts(leaseNotAfter), ts(leaseNotAfter), ts(leaseNotAfter), designationId).stream().findFirst().flatMap(x -> x);
    }

    @Override
    public Optional<Instant> leaseNotAfter(UUID designationId) {
        return jdbc.query("SELECT lease_not_after FROM offline_designations WHERE designation_id = ?",
                (rs, i) -> Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant), designationId).stream().findFirst().flatMap(x -> x);
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    @Override
    public Optional<String> eventStatus(UUID eventId) {
        return jdbc.query("SELECT status FROM events WHERE event_id = ?", (rs, i) -> rs.getString(1), eventId).stream().findFirst();
    }

    @Override
    public Optional<OpenAuthority> openAuthorityOfDevice(UUID deviceId) {
        return jdbc.query("SELECT designation_id, event_id, authority_epoch, state FROM offline_designations WHERE device_id = ? AND state <> 'CLOSED'",
                (rs, i) -> new OpenAuthority(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3), rs.getString(4)), deviceId).stream().findFirst();
    }

    @Override
    public void markCloseCandidate(UUID batchId) {
        jdbc.update("UPDATE offline_sync_batches SET close_candidate = TRUE WHERE batch_id = ?", batchId);
    }

    @Override
    public List<ReviewRow> reviewRows(UUID designationId) {
        return jdbc.query("SELECT idempotency_key, offline_seq, kind, local_decision, authoritative_outcome, reconciliation_status, client_checkin_at FROM offline_observations "
                + "WHERE designation_id = ? AND reconciliation_status <> 'NONE' ORDER BY offline_seq",
                (rs, i) -> new ReviewRow(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()), designationId);
    }
}
