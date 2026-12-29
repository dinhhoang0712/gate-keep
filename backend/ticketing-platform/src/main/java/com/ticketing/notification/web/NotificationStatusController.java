package com.ticketing.notification.web;

import com.ticketing.shared.web.ManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only delivery status for one event, for its ORGANIZER or an ADMIN (current authority via {@link ManagementAccess}).
 * Recipients are masked, error text and payload are never exposed. SENT means the mail provider accepted the message - not inbox delivery.
 */
@RestController
@RequiredArgsConstructor
public class NotificationStatusController {

    private static final Set<String> STATUSES = Set.of("PENDING", "SENT", "FAILED", "UNKNOWN", "SKIPPED");
    private static final Set<String> TYPES = Set.of("TICKET_ISSUED", "TICKET_RESEND", "TICKET_VOIDED", "WAITLIST_OFFERED", "EVENT_CANCELLED");

    private final ManagementAccess access;
    private final JdbcTemplate jdbc;

    public record Item(UUID deliveryId, String type, String recipient, String status, int attempts, Instant nextAttemptAt,
                       String lastErrorCode, UUID ticketId, Instant createdAt, Instant sentAt) {
    }

    public record Page(List<Item> items, int page, int size, long total) {
    }

    @GetMapping("/api/manage/events/{eventId}/notifications")
    public Page list(@PathVariable UUID eventId, @RequestParam(required = false) String status, @RequestParam(required = false) String type,
                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                     @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        if ((status != null && !STATUSES.contains(status)) || (type != null && !TYPES.contains(type)) || page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid filter or paging parameter");
        }
        StringBuilder where = new StringBuilder(" WHERE event_id = ?");
        List<Object> args = new ArrayList<>(List.of(eventId));
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status);
        }
        if (type != null) {
            where.append(" AND notification_type = ?");
            args.add(type);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM notification_deliveries" + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        List<Item> items = jdbc.query("""
                SELECT delivery_id, notification_type, recipient_email, status, attempts, next_attempt_at, last_error_code, ticket_id, created_at, sent_at
                  FROM notification_deliveries""" + where + " ORDER BY created_at DESC, delivery_id LIMIT ? OFFSET ?",
                (rs, i) -> new Item(rs.getObject(1, UUID.class), rs.getString(2), mask(rs.getString(3)), rs.getString(4), rs.getInt(5),
                        "PENDING".equals(rs.getString(4)) ? rs.getTimestamp(6).toInstant() : null, rs.getString(7),
                        rs.getObject(8, UUID.class), rs.getTimestamp(9).toInstant(), rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant()),
                args.toArray());
        return new Page(items, page, size, total == null ? 0 : total);
    }

    /** "nguyen.van@gmail.com" -> "n***@g***.com" */
    static String mask(String email) {
        int at = email.indexOf('@');
        if (at < 1) {
            return "***";
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String host = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return email.charAt(0) + "***@" + (host.isEmpty() ? "" : host.charAt(0)) + "***" + tld;
    }
}
