package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.shared.application.port.TicketUsagePort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class TicketUsageAdapter implements TicketUsagePort {

    private final JdbcTemplate jdbc;

    /** MANDATORY: the lock only protects anything if it lives as long as the caller's transaction. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean voidIfUnused(UUID ticketId, String reason) {
        lockTicket(ticketId);
        Boolean used = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED')", Boolean.class, ticketId);
        if (Boolean.TRUE.equals(used)) {
            return false;
        }
        putVoidedTicket(ticketId, reason, Instant.now());
        return true;
    }

    @Override
    public boolean hasAcceptedAdmission(UUID ticketId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED')", Boolean.class, ticketId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void voidTicket(UUID ticketId, String reason, Instant changedAt) {
        lockTicket(ticketId);
        putVoidedTicket(ticketId, reason, changedAt);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseRefundHold(UUID ticketId) {
        lockTicket(ticketId);
        jdbc.update("DELETE FROM voided_tickets WHERE ticket_id = ? AND reason = ?", ticketId, REFUND_HOLD_REASON);
    }

    @Override
    public boolean usageEstablishable(java.util.Collection<UUID> ticketIds) {
        if (ticketIds.isEmpty()) {
            return true;
        }
        UUID[] ids = ticketIds.toArray(UUID[]::new);
        // D-15 (Technical Lead): neither device revocation, inactivity, the end of the validity window nor elapsed time proves that
        // previously accepted offline scans reached the server, so any device ever designated for the event blocks a voluntary refund
        // once admission has opened for the ticket. Only global (event-less) devices, which hold no offline authority, are ignored.
        Boolean uncertain = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM tickets t JOIN ticket_types tt ON tt.ticket_type_id = t.ticket_type_id
                  WHERE t.ticket_id = ANY (?) AND tt.valid_from <= now()
                    AND EXISTS (SELECT 1 FROM checkin_devices d WHERE d.event_id = t.event_id))
                """, Boolean.class, (Object) ids);
        if (Boolean.TRUE.equals(uncertain)) {
            Integer silent = jdbc.queryForObject("""
                    SELECT count(*) FROM checkin_devices d WHERE d.status = 'ACTIVE' AND d.event_id IN (SELECT event_id FROM tickets WHERE ticket_id = ANY (?))
                      AND (d.last_seen_at IS NULL OR d.last_seen_at < now() - make_interval(mins => ?))
                    """, Integer.class, ids, OFFLINE_SILENCE_WARNING_MINUTES);
            if (silent != null && silent > 0) {
                log.warn("Refund blocked: {} designated gate device(s) silent for over {} minutes while admission is open", silent, OFFLINE_SILENCE_WARNING_MINUTES);
            }
        }
        return !Boolean.TRUE.equals(uncertain);
    }

    private void lockTicket(UUID ticketId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", ps -> ps.setString(1, ticketId.toString()), rs -> null);
    }

    private void putVoidedTicket(UUID ticketId, String reason, Instant changedAt) {
        jdbc.update("""
                INSERT INTO voided_tickets (ticket_id, reason, voided_at) VALUES (?, ?, ?)
                ON CONFLICT (ticket_id) DO NOTHING
                """, ticketId, reason, Timestamp.from(changedAt));
    }
}
