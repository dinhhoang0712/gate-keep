package com.ticketing.notification.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.notification.application.port.NotificationDeliveryPort;
import com.ticketing.notification.domain.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class NotificationDeliveryJdbcAdapter implements NotificationDeliveryPort {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    @Transactional
    public boolean enqueue(String dedupKey, NotificationType type, String recipient, UUID eventId, UUID ticketId,
                           Map<String, String> payload, Instant expiresAt) {
        Instant now = clock.instant();
        if (legacyDelivered(type, dedupKey)) {
            return false; // delivered before V27 (ticket_email_deliveries kept as the legacy dedup record)
        }
        return jdbc.update("""
                INSERT INTO notification_deliveries (delivery_id, dedup_key, notification_type, recipient_email, event_id, ticket_id,
                                                     payload, status, next_attempt_at, expires_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?)
                ON CONFLICT (dedup_key) DO NOTHING
                """, UUID.randomUUID(), dedupKey, type.name(), recipient.trim().toLowerCase(java.util.Locale.ROOT), eventId, ticketId,
                write(payload), ts(now), expiresAt == null ? null : ts(expiresAt), ts(now), ts(now)) == 1;
    }

    @Override
    public boolean enqueueSkipped(String dedupKey, NotificationType type, String recipient, String reasonCode, String reason) {
        Instant now = clock.instant();
        return jdbc.update("""
                INSERT INTO notification_deliveries (delivery_id, dedup_key, notification_type, recipient_email, payload, status, attempts,
                                                     next_attempt_at, last_error_code, last_error, created_at, updated_at)
                VALUES (?, ?, ?, ?, NULL, 'SKIPPED', 0, ?, ?, ?, ?, ?)
                ON CONFLICT (dedup_key) DO NOTHING
                """, UUID.randomUUID(), dedupKey, type.name(), recipient.trim().toLowerCase(java.util.Locale.ROOT), ts(now), reasonCode,
                reason, ts(now), ts(now)) == 1;
    }

    private boolean legacyDelivered(NotificationType type, String dedupKey) {
        if (type != NotificationType.TICKET_ISSUED && type != NotificationType.TICKET_RESEND) {
            return false;
        }
        try {
            UUID kafkaEventId = UUID.fromString(dedupKey.substring(dedupKey.indexOf(':') + 1));
            Integer n = jdbc.queryForObject("SELECT count(*) FROM ticket_email_deliveries WHERE event_id = ?", Integer.class, kafkaEventId);
            return n != null && n > 0;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    @Transactional
    public List<Due> claimDue(int limit, int leaseSeconds, int dailyLimit, int monthlyLimit) {
        Instant now = clock.instant();
        jdbc.execute("SELECT pg_advisory_xact_lock(727001)"); // serialises quota accounting across every instance sharing this database
        long room = Math.min(limit, room(now, dailyLimit, monthlyLimit));
        if (room <= 0) {
            return List.of();
        }
        limit = (int) room;
        return jdbc.query("""
                UPDATE notification_deliveries d
                   SET attempts = d.attempts + 1, lease_until = ?, updated_at = ?
                 WHERE d.delivery_id IN (SELECT delivery_id FROM notification_deliveries
                                          WHERE status = 'PENDING' AND next_attempt_at <= ? AND (lease_until IS NULL OR lease_until < ?)
                                          ORDER BY (notification_type IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')) DESC, next_attempt_at
                                          LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING d.delivery_id, d.dedup_key, d.notification_type, d.recipient_email, d.event_id, d.ticket_id, d.payload,
                          d.attempts, d.expires_at
                """, (rs, i) -> new Due(rs.getObject(1, UUID.class), rs.getString(2), NotificationType.valueOf(rs.getString(3)),
                rs.getString(4), rs.getObject(5, UUID.class), rs.getObject(6, UUID.class), read(rs.getString(7)), rs.getInt(8),
                rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()),
                ts(now.plusSeconds(leaseSeconds)), ts(now), ts(now), ts(now), limit);
    }

    @Override
    public long quotaRoom(int dailyLimit, int monthlyLimit) {
        return room(clock.instant(), dailyLimit, monthlyLimit);
    }

    private long room(Instant now, int dailyLimit, int monthlyLimit) {
        Instant dayStart = now.atZone(java.time.ZoneOffset.UTC).toLocalDate().atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
        Long sentToday = jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE status = 'SENT' AND sent_at >= ?", Long.class, ts(dayStart));
        Long sentMonth = jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE status = 'SENT' AND sent_at >= ?", Long.class, ts(now.minus(java.time.Duration.ofDays(30))));
        Long inFlight = jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE status = 'PENDING' AND lease_until > ?", Long.class, ts(now));
        long f = inFlight == null ? 0 : inFlight;
        return Math.min(dailyLimit - (sentToday == null ? 0 : sentToday) - f, monthlyLimit - (sentMonth == null ? 0 : sentMonth) - f);
    }

    @Override
    public void markSent(UUID id, int attempt) {
        Instant now = clock.instant();
        jdbc.update("""
                UPDATE notification_deliveries SET status = 'SENT', payload = NULL, lease_until = NULL, sent_at = ?, updated_at = ?,
                       last_error_code = NULL, last_error = NULL
                 WHERE delivery_id = ? AND status = 'PENDING' AND attempts = ?
                """, ts(now), ts(now), id, attempt);
    }

    @Override
    public void markRetry(UUID id, int attempt, Instant nextAttemptAt, String errorCode, String error) {
        jdbc.update("""
                UPDATE notification_deliveries SET next_attempt_at = ?, lease_until = NULL, last_error_code = ?, last_error = ?, updated_at = ?
                 WHERE delivery_id = ? AND status = 'PENDING' AND attempts = ?
                """, ts(nextAttemptAt), errorCode, truncate(error), ts(clock.instant()), id, attempt);
    }

    @Override
    public void markTerminal(UUID id, int attempt, String status, String errorCode, String error) {
        jdbc.update("""
                UPDATE notification_deliveries SET status = ?, payload = NULL, lease_until = NULL, last_error_code = ?, last_error = ?, updated_at = ?
                 WHERE delivery_id = ? AND status = 'PENDING' AND attempts = ?
                """, status, errorCode, truncate(error), ts(clock.instant()), id, attempt);
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    private static String truncate(String s) {
        return s == null ? null : s.length() > 300 ? s.substring(0, 300) : s;
    }

    private String write(Map<String, String> payload) {
        try {
            return payload == null ? null : json.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialise notification payload", e);
        }
    }

    private Map<String, String> read(String text) {
        try {
            return text == null ? Collections.emptyMap() : json.readValue(text, new TypeReference<>() {
            });
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read notification payload", e);
        }
    }
}
