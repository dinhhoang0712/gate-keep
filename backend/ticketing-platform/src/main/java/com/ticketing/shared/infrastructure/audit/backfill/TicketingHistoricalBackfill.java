package com.ticketing.shared.infrastructure.audit.backfill;

import com.ticketing.audit.contract.HistoricalImport;
import com.ticketing.audit.contract.HistoricalImport.Result;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import com.ticketing.shared.infrastructure.audit.JdbcAuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * BATCH-12B / WP12-12: imports the verifiable part of Ticketing's historical evidence into Ticketing's own source ledger, so the relay,
 * Kafka, the central store, reconciliation and replay treat it exactly like a live event. The legacy tables stay authoritative business data
 * and are only READ here.
 * <ul>
 *   <li>{@code checkin_records}: one admission event per record, with the SAME deterministic id the live path uses
 *       ({@code AuditIds.transition("CHECKIN_RECORD", id, "ADMISSION")}), so a record that already has a live event can never be doubled.</li>
 *   <li>{@code payment_dispositions}: SYSTEM_OPENED / ACKNOWLEDGE / SYSTEM_CLOSED reuse the live deterministic ids; the human dispositions
 *       get a historical id unless a live event already links the row ({@code legacy_source}/{@code legacy_id}). The legacy {@code actor} is an
 *       e-mail address, so a human actor is stated as unknown, never copied or guessed; SYSTEM rows are SYSTEM by policy.</li>
 *   <li>{@code checkin_devices}: DEVICE_REGISTERED (creator is an e-mail, so unknown) and DEVICE_REVOKED (actor only when the stable
 *       {@code revoked_by_user_id} was recorded).</li>
 * </ul>
 * Not imported (see docs/design/centralized-audit/wp12-12-historical-migration-classification.md): payment_provider_events, voided_tickets,
 * payment_financial_cases as separate events, outbox_events - they are authoritative or operational data, not audit facts with an actor.
 */
public class TicketingHistoricalBackfill {
    private static final Logger log = LoggerFactory.getLogger(TicketingHistoricalBackfill.class);
    static final String SERVICE = "ticketing-platform";

    private final JdbcTemplate jdbc;
    private final JdbcAuditRecorder recorder;
    private final int batchSize;
    private final long limit;

    public TicketingHistoricalBackfill(JdbcTemplate jdbc, JdbcAuditRecorder recorder, int batchSize, long limit) {
        this.jdbc = jdbc;
        this.recorder = recorder;
        this.batchSize = batchSize;
        this.limit = limit;
    }

    public HistoricalImport.Manifest run(boolean dryRun) {
        HistoricalImport.Manifest m = new HistoricalImport.Manifest(SERVICE, dryRun ? "dry-run" : "execute")
                .parameter("batchSize", batchSize).parameter("limit", limit);
        Set<String> linkedLive = linkedLiveEvents();
        long[] budget = {limit <= 0 ? Long.MAX_VALUE : limit};
        checkinRecords(m, dryRun, budget);
        dispositions(m, dryRun, linkedLive, budget);
        devices(m, dryRun, budget);
        log.info("historical audit import ({}) finished: {}", dryRun ? "dry-run" : "execute", m.toJson());
        return m;
    }

    private Set<String> linkedLiveEvents() {
        Set<String> out = new HashSet<>();
        jdbc.query("SELECT envelope->'metadata'->>'legacy_source' AS s, envelope->'metadata'->>'legacy_id' AS i FROM audit_source_event "
                        + "WHERE envelope->'metadata' ? 'legacy_id' AND coalesce(envelope->'metadata'->>'historical_import', '') = ''",
                (java.sql.ResultSet rs) -> {
                    out.add(rs.getString("s") + ":" + rs.getString("i"));
                });
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------------ checkin_records

    private record Checkin(long id, UUID ticketId, UUID eventId, UUID deviceId, String outcome, Instant createdAt, Integer entryNo, String fingerprint) {
    }

    private void checkinRecords(HistoricalImport.Manifest m, boolean dryRun, long[] budget) {
        final String src = "checkin_records";
        long after = 0;
        while (budget[0] > 0) {
            List<Checkin> rows = jdbc.query("SELECT id, ticket_id, event_id, device_id, outcome, created_at, entry_no, request_fingerprint FROM checkin_records WHERE id > ? ORDER BY id LIMIT ?",
                    (rs, i) -> new Checkin(rs.getLong(1), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5),
                            rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), (Integer) rs.getObject(7), rs.getString(8)), after, batchSize);
            if (rows.isEmpty()) {
                return;
            }
            for (Checkin r : rows) {
                after = r.id();
                if (budget[0]-- <= 0) {
                    return;
                }
                m.count(src, "scanned");
                if (r.createdAt() == null || r.outcome() == null) {
                    m.count(src, "excluded:INCOMPLETE_LEGACY_ROW");
                    continue;
                }
                boolean unauthenticated = "DEVICE_NOT_FOUND".equals(r.outcome()) || "DEVICE_REVOKED".equals(r.outcome());
                boolean accepted = "ACCEPTED".equals(r.outcome());
                String action = accepted ? "ADMISSION_ACCEPTED" : unauthenticated ? "ADMISSION_REJECTED_UNAUTHENTICATED"
                        : "DUPLICATE".equals(r.outcome()) ? "ADMISSION_DUPLICATE" : "ADMISSION_REJECTED";
                boolean device = !unauthenticated && r.deviceId() != null;
                AuditActor actor = device ? AuditActor.device(r.deviceId()) : AuditActor.unauthenticated();
                String actorState = device ? HistoricalImport.ACTOR_DEVICE_RECORDED : HistoricalImport.ACTOR_UNAUTHENTICATED_BY_OUTCOME;
                String prefix = r.fingerprint() == null ? null : r.fingerprint().substring(0, Math.min(16, r.fingerprint().length()));
                var b = AuditFact.of(action, accepted ? "SUCCESS" : "DENIED", actor, "ADMISSION", r.ticketId()).scope(r.eventId())
                        .reason(accepted ? null : r.outcome());
                if (accepted) {
                    b.after("entry_no", r.entryNo(), "outcome", r.outcome());
                } else {
                    b.after("outcome", r.outcome());
                }
                if (unauthenticated) {
                    b.metadata("ticket_id", r.ticketId(), "legacy_source", src, "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER, "actor_state", actorState);
                } else {
                    b.metadata("record_id", r.id(), "request_fingerprint_prefix", prefix, "ticket_id", r.ticketId(), "legacy_source", src, "legacy_id", r.id(),
                            "historical_import", HistoricalImport.MARKER, "actor_state", actorState);
                }
                submit(m, src, AuditIds.transition("CHECKIN_RECORD", r.id(), "ADMISSION"), r.createdAt(), b.build(), dryRun);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------------ payment_dispositions

    private record Disposition(long id, UUID caseId, String action, String actor, String actorRole, Instant occurredAt, String previous, String next,
                               UUID paymentRequestId, UUID reservationId, String caseType, String severity) {
    }

    private void dispositions(HistoricalImport.Manifest m, boolean dryRun, Set<String> linkedLive, long[] budget) {
        final String src = "payment_dispositions";
        long after = 0;
        while (budget[0] > 0) {
            List<Disposition> rows = jdbc.query("SELECT d.disposition_id, d.case_id, d.action, d.actor, d.actor_role, d.occurred_at, d.previous_state, d.new_state, "
                            + "c.payment_request_id, c.reservation_id, c.case_type, c.severity FROM payment_dispositions d JOIN payment_financial_cases c ON c.case_id = d.case_id "
                            + "WHERE d.disposition_id > ? ORDER BY d.disposition_id LIMIT ?",
                    (rs, i) -> new Disposition(rs.getLong(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant(),
                            rs.getString(7), rs.getString(8), rs.getObject(9, UUID.class), rs.getObject(10, UUID.class), rs.getString(11), rs.getString(12)), after, batchSize);
            if (rows.isEmpty()) {
                return;
            }
            for (Disposition r : rows) {
                after = r.id();
                if (budget[0]-- <= 0) {
                    return;
                }
                m.count(src, "scanned");
                if (linkedLive.contains(src + ":" + r.id())) {
                    m.count(src, "ALREADY_PRESENT_LINKED_LIVE");
                    continue;
                }
                boolean system = "SYSTEM".equals(r.actorRole());
                AuditActor actor = system ? AuditActor.system() : new AuditActor("USER", null, null, "NONE", "UNKNOWN");
                String actorState = system ? HistoricalImport.ACTOR_SYSTEM_BY_POLICY : HistoricalImport.ACTOR_UNKNOWN_LEGACY;
                String legacy = "legacy_source";
                UUID id;
                AuditFact fact;
                switch (r.action()) {
                    case "SYSTEM_OPENED" -> {
                        id = AuditIds.transition("FINANCIAL_CASE", r.caseId(), "OPENED");
                        fact = AuditFact.success("FINANCIAL_CASE_OPENED", actor, "FINANCIAL_CASE", r.caseId())
                                .after("state", "OPEN", "case_type", r.caseType(), "severity", r.severity())
                                .metadata("payment_request_id", r.paymentRequestId(), "reservation_id", r.reservationId(), legacy, src, "legacy_id", r.id(),
                                        "historical_import", HistoricalImport.MARKER, "actor_state", actorState).build();
                    }
                    case "ACKNOWLEDGE" -> {
                        id = AuditIds.transition("FINANCIAL_CASE", r.caseId(), "ACKNOWLEDGED");
                        fact = AuditFact.success("FINANCIAL_CASE_ACKNOWLEDGED", actor, "FINANCIAL_CASE", r.caseId())
                                .before("state", r.previous()).after("state", r.next())
                                .metadata("disposition_id", r.id(), "payment_request_id", r.paymentRequestId(), legacy, src, "legacy_id", r.id(),
                                        "historical_import", HistoricalImport.MARKER, "actor_state", actorState).build();
                    }
                    default -> {
                        id = "SYSTEM_CLOSED".equals(r.action()) ? AuditIds.transition("FINANCIAL_CASE", r.caseId(), "SYSTEM_CLOSED")
                                : HistoricalImport.eventId(SERVICE, src, r.id());
                        fact = AuditFact.success("FINANCIAL_CASE_DISPOSITION", actor, "FINANCIAL_CASE", r.caseId())
                                .before("state", r.previous()).after("state", r.next())
                                .metadata("disposition_id", r.id(), "disposition_action", r.action(), "payment_request_id", r.paymentRequestId(), legacy, src, "legacy_id", r.id(),
                                        "historical_import", HistoricalImport.MARKER, "actor_state", actorState).build();
                    }
                }
                submit(m, src, id, r.occurredAt(), fact, dryRun);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------------ checkin_devices

    private record Device(long id, UUID deviceId, UUID eventId, String status, Instant createdAt, Instant revokedAt, UUID revokedByUserId) {
    }

    private void devices(HistoricalImport.Manifest m, boolean dryRun, long[] budget) {
        final String src = "checkin_devices";
        long after = 0;
        while (budget[0] > 0) {
            List<Device> rows = jdbc.query("SELECT id, device_id, event_id, status, created_at, revoked_at, revoked_by_user_id FROM checkin_devices WHERE id > ? ORDER BY id LIMIT ?",
                    (rs, i) -> new Device(rs.getLong(1), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getTimestamp(5).toInstant(),
                            rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), rs.getObject(7, UUID.class)), after, batchSize);
            if (rows.isEmpty()) {
                return;
            }
            for (Device r : rows) {
                after = r.id();
                if (budget[0]-- <= 0) {
                    return;
                }
                m.count(src, "scanned");
                AuditActor unknown = new AuditActor("USER", null, null, "NONE", "UNKNOWN");
                submit(m, src, AuditIds.transition("DEVICE", r.deviceId(), "REGISTERED"), r.createdAt(),
                        AuditFact.success("DEVICE_REGISTERED", unknown, "DEVICE", r.deviceId()).scope(r.eventId()).after("status", "ACTIVE")
                                .metadata("legacy_source", src, "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER, "actor_state", HistoricalImport.ACTOR_UNKNOWN_LEGACY).build(), dryRun);
                if ("REVOKED".equals(r.status()) && r.revokedAt() != null) {
                    boolean known = r.revokedByUserId() != null;
                    AuditActor actor = known ? AuditActor.user(r.revokedByUserId(), null, "LEGACY_RECORDED") : unknown;
                    submit(m, src, AuditIds.transition("DEVICE", r.deviceId(), "REVOKED"), r.revokedAt(),
                            AuditFact.success("DEVICE_REVOKED", actor, "DEVICE", r.deviceId()).scope(r.eventId()).before("status", "ACTIVE").after("status", "REVOKED")
                                    .metadata("legacy_source", src, "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER,
                                            "actor_state", known ? HistoricalImport.ACTOR_RECORDED_ID : HistoricalImport.ACTOR_UNKNOWN_LEGACY).build(), dryRun);
                }
            }
        }
    }

    private void submit(HistoricalImport.Manifest m, String src, UUID eventId, Instant at, AuditFact fact, boolean dryRun) {
        m.eligible(src, eventId);
        Result result = recorder.recordHistorical(eventId, at, fact, dryRun);
        m.count(src, result.name());
    }
}
