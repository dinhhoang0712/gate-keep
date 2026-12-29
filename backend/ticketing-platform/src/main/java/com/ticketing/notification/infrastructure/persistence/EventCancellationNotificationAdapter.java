package com.ticketing.notification.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.shared.application.port.EventCancellationNotificationPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class EventCancellationNotificationAdapter implements EventCancellationNotificationPort {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int enqueueForCancelledEvent(UUID eventId, String eventName, String reason) {
        String payload;
        try {
            payload = json.writeValueAsString(Map.of("eventName", eventName == null ? "" : eventName, "reason", reason == null ? "" : reason));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Timestamp now = Timestamp.from(clock.instant());
        // Owner and holder are both told (a gift's buyer and its recipient); one row per distinct address, one per event+type.
        return jdbc.update("""
                INSERT INTO notification_deliveries (delivery_id, dedup_key, notification_type, recipient_email, event_id, payload,
                                                     status, next_attempt_at, created_at, updated_at)
                SELECT gen_random_uuid(), 'EVENT_CANCELLED:' || ?::text || ':' || r.email, 'EVENT_CANCELLED', r.email, ?, ?, 'PENDING', ?, ?, ?
                  FROM (SELECT DISTINCT lower(a.email) AS email
                          FROM tickets t CROSS JOIN LATERAL (VALUES (t.owner_email), (t.holder_email)) AS a(email)
                         WHERE t.event_id = ? AND t.status IN ('ISSUED', 'RESERVED') AND a.email IS NOT NULL AND a.email <> '') r
                ON CONFLICT (dedup_key) DO NOTHING
                """, eventId, eventId, payload, now, now, now, eventId);
    }
}
