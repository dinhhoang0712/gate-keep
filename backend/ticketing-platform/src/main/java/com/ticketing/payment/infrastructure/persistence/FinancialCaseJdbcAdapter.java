package com.ticketing.payment.infrastructure.persistence;

import com.ticketing.payment.application.port.FinancialCasePort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FinancialCaseJdbcAdapter implements FinancialCasePort {

    private static final String COLS = "case_id, payment_request_id, reservation_id, case_type, severity, state, provider_environment, "
            + "opened_at, ack_due_at, action_due_at, acknowledged_at, acknowledged_by, closed_at, close_reason, summary, "
            + "(state <> 'CLOSED' AND (action_due_at < now() OR (state = 'OPEN' AND ack_due_at < now()))) AS overdue";

    private static final RowMapper<FinancialCase> CASE = (rs, i) -> new FinancialCase(rs.getObject(1, UUID.class),
            rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getString(6),
            rs.getString(7), inst(rs.getTimestamp(8)), inst(rs.getTimestamp(9)), inst(rs.getTimestamp(10)),
            inst(rs.getTimestamp(11)), rs.getString(12), inst(rs.getTimestamp(13)), rs.getString(14), rs.getString(15),
            rs.getBoolean(16));

    private final JdbcTemplate jdbc;
    private final com.ticketing.shared.application.port.AuditPort audit;

    private static Instant inst(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public boolean open(CaseDraft d) {
        // One statement: the dedup index arbitrates concurrent detectors, and the SYSTEM_OPENED disposition exists iff the case does.
        boolean opened = jdbc.update("""
                WITH ins AS (
                  INSERT INTO payment_financial_cases(payment_request_id, reservation_id, case_type, dedup_key, severity,
                      provider_environment, ack_due_at, action_due_at, summary)
                  VALUES (?,?,?,?,?,?, now() + interval '24 hours', now() + interval '48 hours', ?)
                  ON CONFLICT (payment_request_id, case_type, dedup_key) WHERE state <> 'CLOSED' DO NOTHING
                  RETURNING case_id)
                INSERT INTO payment_dispositions(case_id, action, actor, actor_role, reason, previous_state, new_state)
                SELECT case_id, 'SYSTEM_OPENED', 'system', 'SYSTEM', ?, 'OPEN', 'OPEN' FROM ins
                """, d.paymentRequestId(), d.reservationId(), d.caseType(), d.dedupKey() == null ? "-" : d.dedupKey(), d.severity(),
                d.providerEnvironment() == null ? "UNKNOWN_LEGACY" : d.providerEnvironment(), cut(d.summary(), 500),
                cut(d.summary(), 1000)) == 1;
        if (opened) {
            // AE-PAY-003: same transaction as the case and its SYSTEM_OPENED disposition (payment_dispositions stays the legacy evidence).
            // Only the case type, severity and state are emitted: no provider payload, no summary text, no amounts.
            UUID caseId = jdbc.queryForObject("SELECT case_id FROM payment_financial_cases WHERE payment_request_id = ? AND case_type = ? AND dedup_key = ? AND state <> 'CLOSED'",
                    UUID.class, d.paymentRequestId(), d.caseType(), d.dedupKey() == null ? "-" : d.dedupKey());
            audit.recordOnce(com.ticketing.shared.domain.AuditIds.transition("FINANCIAL_CASE", caseId, "OPENED"),
                    com.ticketing.shared.domain.AuditFact.success("FINANCIAL_CASE_OPENED", com.ticketing.shared.domain.AuditActor.system(), "FINANCIAL_CASE", caseId)
                            .after("state", "OPEN", "case_type", d.caseType(), "severity", d.severity())
                            .metadata("payment_request_id", d.paymentRequestId(), "reservation_id", d.reservationId()).build());
        }
        return opened;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public int closeOpen(UUID paymentRequestId, Collection<String> caseTypes, String closeReason) {
        if (caseTypes.isEmpty()) {
            return 0;
        }
        String in = String.join(",", caseTypes.stream().map(t -> "?").toList());
        List<Object> args = new ArrayList<>();
        args.add(paymentRequestId);
        args.addAll(caseTypes);
        args.add(closeReason);
        // The audit row must carry the state the case really had (OPEN, ACKNOWLEDGED or ACTION_RECORDED), so it is read under the row lock
        // in the same statement that closes the case.
        List<Object[]> closed = jdbc.query("WITH old AS (SELECT case_id, state AS prev FROM payment_financial_cases "
                + "WHERE payment_request_id=? AND state <> 'CLOSED' AND case_type IN (" + in + ") FOR UPDATE) "
                + "UPDATE payment_financial_cases c SET state='CLOSED', closed_at=now(), close_reason=? FROM old WHERE c.case_id = old.case_id "
                + "RETURNING c.case_id, old.prev",
                (rs, i) -> new Object[]{rs.getObject(1, UUID.class), rs.getString(2)}, args.toArray());
        for (Object[] row : closed) {
            Long dispositionId = jdbc.queryForObject("INSERT INTO payment_dispositions(case_id, action, actor, actor_role, reason, previous_state, new_state) "
                    + "VALUES (?, 'SYSTEM_CLOSED', 'system', 'SYSTEM', ?, ?, 'CLOSED') RETURNING disposition_id", Long.class, row[0], closeReason, row[1]);
            audit.recordOnce(com.ticketing.shared.domain.AuditIds.transition("FINANCIAL_CASE", row[0], "SYSTEM_CLOSED"),
                    com.ticketing.shared.domain.AuditFact.success("FINANCIAL_CASE_DISPOSITION", com.ticketing.shared.domain.AuditActor.system(), "FINANCIAL_CASE", row[0])
                            .before("state", row[1]).after("state", "CLOSED")
                            .metadata("disposition_id", dispositionId, "disposition_action", "SYSTEM_CLOSED", "payment_request_id", paymentRequestId, "legacy_source", "payment_dispositions", "legacy_id", dispositionId).build());
        }
        return closed.size();
    }

    private static String where(String state, String type, String severity, boolean overdueOnly, List<Object> args) {
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        if (state != null && !state.isBlank()) {
            w.append(" AND state = ?");
            args.add(state);
        }
        if (type != null && !type.isBlank()) {
            w.append(" AND case_type = ?");
            args.add(type);
        }
        if (severity != null && !severity.isBlank()) {
            w.append(" AND severity = ?");
            args.add(severity);
        }
        if (overdueOnly) {
            w.append(" AND state <> 'CLOSED' AND (action_due_at < now() OR (state = 'OPEN' AND ack_due_at < now()))");
        }
        return w.toString();
    }

    @Override
    public List<FinancialCase> list(String state, String caseType, String severity, boolean overdueOnly, int page, int size) {
        List<Object> args = new ArrayList<>();
        String w = where(state, caseType, severity, overdueOnly, args);
        args.add(size);
        args.add((long) page * size);
        return jdbc.query("SELECT " + COLS + " FROM payment_financial_cases" + w
                + " ORDER BY (state = 'CLOSED'), (severity = 'HIGH') DESC, ack_due_at, case_id LIMIT ? OFFSET ?", CASE, args.toArray());
    }

    @Override
    public long count(String state, String caseType, String severity, boolean overdueOnly) {
        List<Object> args = new ArrayList<>();
        String w = where(state, caseType, severity, overdueOnly, args);
        Long n = jdbc.queryForObject("SELECT count(*) FROM payment_financial_cases" + w, Long.class, args.toArray());
        return n == null ? 0 : n;
    }

    @Override
    public Optional<FinancialCase> find(UUID caseId) {
        return jdbc.query("SELECT " + COLS + " FROM payment_financial_cases WHERE case_id = ?", CASE, caseId).stream().findFirst();
    }

    @Override
    public List<FinancialCase> findForPayment(UUID paymentRequestId) {
        return jdbc.query("SELECT " + COLS + " FROM payment_financial_cases WHERE payment_request_id = ? ORDER BY opened_at, case_id",
                CASE, paymentRequestId);
    }

    @Override
    public List<Disposition> dispositions(UUID caseId) {
        return jdbc.query("SELECT disposition_id, case_id, action, actor, actor_role, occurred_at, reason, evidence_type, "
                + "evidence_reference, previous_state, new_state FROM payment_dispositions WHERE case_id = ? ORDER BY disposition_id",
                (rs, i) -> new Disposition(rs.getLong(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5),
                        inst(rs.getTimestamp(6)), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11)),
                caseId);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public boolean acknowledge(UUID caseId, String actor, String reason) {
        int n = jdbc.update("UPDATE payment_financial_cases SET state='ACKNOWLEDGED', acknowledged_at=now(), acknowledged_by=? "
                + "WHERE case_id=? AND state='OPEN'", actor, caseId);
        if (n == 1) {
            Long dispositionId = jdbc.queryForObject("INSERT INTO payment_dispositions(case_id, action, actor, actor_role, reason, previous_state, new_state) "
                    + "VALUES (?, 'ACKNOWLEDGE', ?, 'ADMIN', ?, 'OPEN', 'ACKNOWLEDGED') RETURNING disposition_id", Long.class, caseId, actor, cut(reason, 1000));
            UUID paymentRequestId = jdbc.queryForObject("SELECT payment_request_id FROM payment_financial_cases WHERE case_id = ?", UUID.class, caseId);
            // AE-PAY-005: same transaction; only the first acknowledgement changes state, a repeat returns false and records nothing.
            audit.recordOnce(com.ticketing.shared.domain.AuditIds.transition("FINANCIAL_CASE", caseId, "ACKNOWLEDGED"),
                    com.ticketing.shared.domain.AuditFact.success("FINANCIAL_CASE_ACKNOWLEDGED", audit.currentActor(), "FINANCIAL_CASE", caseId)
                            .before("state", "OPEN").after("state", "ACKNOWLEDGED")
                            .metadata("disposition_id", dispositionId, "payment_request_id", paymentRequestId, "legacy_source", "payment_dispositions", "legacy_id", dispositionId).build());
        }
        return n == 1;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public boolean disposition(UUID caseId, String action, String newState, String closeReason, String actor, String reason,
                               String evidenceType, String evidenceReference) {
        var locked = jdbc.query("SELECT state, payment_request_id FROM payment_financial_cases WHERE case_id=? FOR UPDATE",
                (rs, i) -> new Object[]{rs.getString(1), rs.getObject(2, UUID.class)}, caseId).stream().findFirst().orElse(null);
        String previous = locked == null ? null : (String) locked[0];
        if (previous == null || "CLOSED".equals(previous)) {
            return false;
        }
        if ("CLOSED".equals(newState)) {
            jdbc.update("UPDATE payment_financial_cases SET state='CLOSED', closed_at=now(), close_reason=? WHERE case_id=?", closeReason, caseId);
        } else {
            jdbc.update("UPDATE payment_financial_cases SET state=? WHERE case_id=?", newState, caseId);
        }
        Long dispositionId = jdbc.queryForObject("INSERT INTO payment_dispositions(case_id, action, actor, actor_role, reason, evidence_type, evidence_reference, "
                + "previous_state, new_state) VALUES (?,?,?, 'ADMIN', ?,?,?,?,?) RETURNING disposition_id", Long.class, caseId, action, actor, cut(reason, 1000),
                evidenceType, cut(evidenceReference, 500), previous, newState);
        // AE-PAY-004: same transaction, last statement. The reason text and the evidence reference stay in payment_dispositions only.
        audit.record(com.ticketing.shared.domain.AuditFact.success("FINANCIAL_CASE_DISPOSITION", audit.currentActor(), "FINANCIAL_CASE", caseId)
                .before("state", previous).after("state", newState)
                .metadata("disposition_id", dispositionId, "disposition_action", action, "payment_request_id", locked[1], "legacy_source", "payment_dispositions", "legacy_id", dispositionId).build());
        return true;
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
