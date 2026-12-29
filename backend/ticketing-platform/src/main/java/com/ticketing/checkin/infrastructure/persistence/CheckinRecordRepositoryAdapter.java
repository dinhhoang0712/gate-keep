package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.checkin.application.port.AcceptResult;
import com.ticketing.checkin.application.port.AdmissionRequest;
import com.ticketing.checkin.application.port.CheckinRecordRepositoryPort;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CheckinRecordRepositoryAdapter implements CheckinRecordRepositoryPort {

    private final SpringDataCheckinRecordJpaRepository jpaRepository;
    private final JdbcTemplate jdbc;
    private final com.ticketing.shared.application.port.AuditPort audit;

    /** Same namespace/key derivation as catalog's EventRepositoryAdapter event admission gate (must stay identical). */
    private static final int GATE_NAMESPACE = 0x0B03_0001;

    @Value("${ticketing.catalog.event-admission-gate:shared}")
    private String gateMode = "shared";

    @Override
    @Transactional(readOnly = true)
    public Optional<CheckinRecord> findAuthenticatedByIdempotencyKey(UUID idempotencyKey) {
        return jdbc.query("""
                SELECT * FROM checkin_records WHERE idempotency_key = ? AND outcome NOT IN ('DEVICE_NOT_FOUND', 'DEVICE_REVOKED')
                """, (rs, i) -> toDomain(rs), idempotencyKey).stream().findFirst();
    }

    @Override
    @Transactional
    public boolean insert(CheckinRecord record) {
        List<Long> inserted = jdbc.queryForList(INSERT_SQL + " RETURNING id", Long.class, record.getTicketId(), record.getEventId(), record.getDeviceId(),
                record.getIdempotencyKey(), ts(record.getClientCheckinAt()), ts(record.getServerReceivedAt()), record.getOutcome().name(), record.getDetail(),
                ts(record.getCreatedAt()), record.getEntryNo(), record.getRequestFingerprint());
        if (inserted.isEmpty()) {
            return false; // ON CONFLICT DO NOTHING: a replay or lost race creates no record and therefore no audit event
        }
        auditAdmission(record, inserted.get(0));
        return true;
    }

    /**
     * AE-ADM-001/002/003/006: one audit event per NEW checkin_records row, in the same transaction as that row (and, for ACCEPTED, as the
     * authoritative admission decision under its G/L1/L6/L7 locks: the audit insert takes no business lock and is the last statement).
     * The event id derives from the record id, so it cannot be recorded twice. No QR payload, device key, holder name or e-mail is copied.
     */
    private void auditAdmission(CheckinRecord record, long recordId) {
        CheckinOutcome outcome = record.getOutcome();
        boolean unauthenticated = outcome == CheckinOutcome.DEVICE_NOT_FOUND || outcome == CheckinOutcome.DEVICE_REVOKED;
        String action = outcome == CheckinOutcome.ACCEPTED ? "ADMISSION_ACCEPTED"
                : unauthenticated ? "ADMISSION_REJECTED_UNAUTHENTICATED"
                : outcome == CheckinOutcome.DUPLICATE ? "ADMISSION_DUPLICATE" : "ADMISSION_REJECTED";
        var actor = unauthenticated || record.getDeviceId() == null
                ? com.ticketing.shared.domain.AuditActor.unauthenticated() : com.ticketing.shared.domain.AuditActor.device(record.getDeviceId());
        String prefix = record.getRequestFingerprint() == null ? null : record.getRequestFingerprint().substring(0, Math.min(16, record.getRequestFingerprint().length()));
        var fact = com.ticketing.shared.domain.AuditFact.of(action, outcome == CheckinOutcome.ACCEPTED ? "SUCCESS" : "DENIED", actor, "ADMISSION", record.getTicketId())
                .scope(record.getEventId()).reason(outcome == CheckinOutcome.ACCEPTED ? null : outcome.name());
        switch (action) {
            case "ADMISSION_ACCEPTED" -> fact.after("entry_no", record.getEntryNo(), "outcome", outcome)
                    .metadata("record_id", recordId, "request_fingerprint_prefix", prefix, "ticket_id", record.getTicketId(), "legacy_source", "checkin_records", "legacy_id", recordId);
            case "ADMISSION_REJECTED_UNAUTHENTICATED" -> fact.after("outcome", outcome).metadata("ticket_id", record.getTicketId(), "legacy_source", "checkin_records", "legacy_id", recordId);
            default -> fact.after("outcome", outcome).metadata("record_id", recordId, "request_fingerprint_prefix", prefix, "ticket_id", record.getTicketId(), "legacy_source", "checkin_records", "legacy_id", recordId);
        }
        audit.recordOnce(com.ticketing.shared.domain.AuditIds.transition("CHECKIN_RECORD", recordId, "ADMISSION"), fact.build());
    }

    private static final String INSERT_SQL = """
            INSERT INTO checkin_records
                (ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome, detail, created_at, entry_no, request_fingerprint)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT DO NOTHING
            """;

    private void acquireEventGate(UUID eventId) {
        String mode = gateMode == null ? "shared" : gateMode.trim().toLowerCase(java.util.Locale.ROOT);
        if (mode.equals("off")) {
            return;
        }
        long msb = eventId.getMostSignificantBits();
        long lsb = eventId.getLeastSignificantBits();
        int key = (int) (msb ^ (msb >>> 32) ^ lsb ^ (lsb >>> 32));
        String function = mode.equals("exclusive") ? "pg_advisory_xact_lock" : "pg_advisory_xact_lock_shared";
        jdbc.query("SELECT " + function + "(?, ?)", ps -> { ps.setInt(1, GATE_NAMESPACE); ps.setInt(2, key); }, rs -> null);
    }

    @Override
    @Transactional
    public AcceptResult tryAccept(AdmissionRequest request) {
        CheckinRecord record = request.record();
        UUID ticketId = record.getTicketId();
        UUID eventId = record.getEventId();
        // Lock order G -> L1 -> L6 -> L7. Nothing earlier is acquired after a later lock.
        acquireEventGate(eventId);
        var event = jdbc.query("SELECT status, ends_at FROM events WHERE event_id = ? FOR SHARE",
                (rs, i) -> new Object[]{rs.getString(1), rs.getTimestamp(2).toInstant()}, eventId).stream().findFirst().orElse(null);
        String eventStatus = event == null ? null : (String) event[0];
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", ps -> ps.setString(1, ticketId.toString()), rs -> null);
        String deviceStatus = jdbc.query("SELECT status FROM checkin_devices WHERE device_id = ? FOR SHARE", (rs, i) -> rs.getString(1), request.deviceId())
                .stream().findFirst().orElse(null);

        if (!"ACTIVE".equals(deviceStatus)) {
            return AcceptResult.DEVICE_REVOKED;
        }
        if (eventStatus == null) {
            return AcceptResult.UNKNOWN_TICKET;
        }
        if ("CANCELLED".equals(eventStatus)) {
            return AcceptResult.EVENT_CANCELLED;
        }
        // PUBLISHED whose end is reached is effectively COMPLETED in this domain (Event#isTimeEligible), hence not active.
        if (!"PUBLISHED".equals(eventStatus) || !((Instant) event[1]).isAfter(request.receivedAt())) {
            return AcceptResult.EVENT_NOT_ACTIVE;
        }
        var ticket = jdbc.query("SELECT status, event_id FROM tickets WHERE ticket_id = ?",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)}, ticketId).stream().findFirst().orElse(null);
        if (ticket == null) {
            return AcceptResult.UNKNOWN_TICKET;
        }
        if (!eventId.toString().equalsIgnoreCase(ticket[1])) {
            return AcceptResult.WRONG_EVENT;
        }
        // PD-05: half-open [validFrom, validUntil), server clock.
        if (request.receivedAt().isBefore(request.validFrom()) || !request.receivedAt().isBefore(request.validUntil())) {
            return AcceptResult.EXPIRED_WINDOW;
        }
        // Allow-list: only an ISSUED ticket may be admitted; any other or future status is rejected by default.
        if (!"ISSUED".equals(ticket[0])) {
            return AcceptResult.VOIDED;
        }
        // Deny holds on top of the allow-list: void/refund-claim hold rows and a refunded payment (older refunds may predate synchronous revocation).
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM voided_tickets WHERE ticket_id = ?)
                    OR EXISTS (
                        SELECT 1 FROM tickets t
                        JOIN payment_requests p ON p.reservation_id = t.reservation_id
                        WHERE t.ticket_id = ? AND p.status = 'REFUNDED')
                """, Boolean.class, ticketId, ticketId))) {
            return AcceptResult.VOIDED;
        }
        Integer used = jdbc.queryForObject("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", Integer.class, ticketId);
        int next = (used == null ? 0 : used) + 1;
        if (next > Math.max(1, request.maxEntries())) {
            return AcceptResult.ALL_ENTRIES_USED;
        }
        record.setEntryNo(next);
        if (insert(record)) {
            return AcceptResult.ACCEPTED;
        }
        record.setEntryNo(null);
        return AcceptResult.KEY_CONFLICT; // request identity (or, impossibly under the lock, the entry) already taken
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    @Override
    @Transactional(readOnly = true)
    public long countByEventIdAndOutcome(UUID eventId, CheckinOutcome outcome) {
        return jpaRepository.countByEventIdAndOutcome(eventId, outcome.name());
    }

    private static CheckinRecord toDomain(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp client = rs.getTimestamp("client_checkin_at");
        int entry = rs.getInt("entry_no");
        Integer entryNo = rs.wasNull() ? null : entry;
        return CheckinRecord.builder()
                .id(rs.getLong("id"))
                .ticketId(rs.getObject("ticket_id", UUID.class))
                .eventId(rs.getObject("event_id", UUID.class))
                .deviceId(rs.getObject("device_id", UUID.class))
                .idempotencyKey(rs.getObject("idempotency_key", UUID.class))
                .clientCheckinAt(client == null ? null : client.toInstant())
                .serverReceivedAt(rs.getTimestamp("server_received_at").toInstant())
                .outcome(CheckinOutcome.valueOf(rs.getString("outcome")))
                .detail(rs.getString("detail"))
                .createdAt(rs.getTimestamp("created_at").toInstant())
                .entryNo(entryNo)
                .requestFingerprint(rs.getString("request_fingerprint"))
                .build();
    }
}
