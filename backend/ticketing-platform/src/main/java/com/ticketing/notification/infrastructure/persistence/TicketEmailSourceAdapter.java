package com.ticketing.notification.infrastructure.persistence;

import com.ticketing.notification.application.port.TicketEmailSourcePort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TicketEmailSourceAdapter implements TicketEmailSourcePort {
    private final JdbcTemplate jdbc;

    @Override
    public Optional<TicketMailView> find(UUID ticketId) {
        return jdbc.query("""
                SELECT t.ticket_id, t.status, t.qr_payload, e.name, e.venue, e.starts_at, e.status
                  FROM tickets t JOIN events e ON e.event_id = t.event_id WHERE t.ticket_id = ?
                """, (rs, i) -> new TicketMailView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getString(7)), ticketId).stream().findFirst();
    }
}
