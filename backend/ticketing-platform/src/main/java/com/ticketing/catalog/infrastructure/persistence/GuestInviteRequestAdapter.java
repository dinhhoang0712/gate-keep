package com.ticketing.catalog.infrastructure.persistence;

import com.ticketing.catalog.application.port.GuestInviteRequestPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class GuestInviteRequestAdapter implements GuestInviteRequestPort {
    private final JdbcTemplate jdbc;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Claim claim(UUID eventId, String key, String fingerprint, String actor) {
        int inserted = jdbc.update("""
                INSERT INTO guest_invite_requests (event_id, idempotency_key, request_fingerprint, created_by) VALUES (?, ?, ?, ?)
                ON CONFLICT (event_id, idempotency_key) DO NOTHING
                """, eventId, key, fingerprint, actor);
        if (inserted == 1) {
            return new Claim(Outcome.NEW, List.of());
        }
        return jdbc.query("SELECT request_fingerprint, ticket_ids FROM guest_invite_requests WHERE event_id = ? AND idempotency_key = ?",
                rs -> {
                    rs.next();
                    if (!rs.getString(1).equals(fingerprint)) {
                        return new Claim(Outcome.CONFLICT, List.of());
                    }
                    return new Claim(Outcome.REPLAY, Arrays.asList((UUID[]) rs.getArray(2).getArray()));
                }, eventId, key);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(UUID eventId, String key, List<UUID> ticketIds) {
        jdbc.update(con -> {
            var ps = con.prepareStatement("UPDATE guest_invite_requests SET ticket_ids = ? WHERE event_id = ? AND idempotency_key = ?");
            ps.setArray(1, con.createArrayOf("uuid", ticketIds.toArray()));
            ps.setObject(2, eventId);
            ps.setString(3, key);
            return ps;
        });
    }
}
