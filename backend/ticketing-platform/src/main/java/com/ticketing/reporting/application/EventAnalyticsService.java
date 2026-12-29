package com.ticketing.reporting.application;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * FR-RPT-04 / FR-RPT-05 (BRule-029, PD-14). Views are deduplicated per (event, viewId); the daily series is bucketed by the caller's local day
 * (zero-filled, chronological). Money per day follows the metric dictionary (docs/design/batch-11/02-Metric-Dictionary.md): collected is bucketed by
 * the payment's confirmation instant, refunded by the provider-confirmed refund instant; a payment is counted exactly once because
 * payment_requests.reservation_id is UNIQUE and the ticket join is pre-aggregated per reservation.
 */
@Service
@RequiredArgsConstructor
public class EventAnalyticsService {

    public static final String CURRENCY = "VND";
    private static final List<Integer> ALLOWED_DAYS = List.of(7, 30, 90);

    private final JdbcTemplate jdbc;

    public record Day(String date, long views, long ticketsSold, long freeTickets, long revenueCents, long refundedCents, long netCents) {
    }

    public record Totals(long views, long ticketsSold, long freeTickets, long collectedCents, long refundedCents, long netCents) {
    }

    public record Analytics(long views, String timezone, String currency, Instant asOf, Instant from, Instant until, List<Day> daily,
                            Totals totals, Totals previousTotals) {
    }

    /** @return true when this call counted a view (false: a retry of an already counted viewId). */
    @Transactional
    public boolean recordView(UUID eventId, UUID viewId) {
        // A management page, an unpublished or an ended event never increments this public metric (FR-RPT-04).
        Integer open = jdbc.queryForObject("SELECT count(*) FROM events WHERE event_id = ? AND status = 'PUBLISHED' AND ends_at > now()",
                Integer.class, eventId);
        if (open == null || open == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        }
        if (viewId != null) {
            int inserted = jdbc.update("INSERT INTO event_view_log(event_id, view_id) VALUES (?, ?) ON CONFLICT DO NOTHING", eventId, viewId);
            if (inserted == 0) {
                return false;
            }
        }
        jdbc.update("""
                INSERT INTO event_views(event_id, view_count) VALUES (?, 1)
                ON CONFLICT(event_id) DO UPDATE SET view_count = event_views.view_count + 1
                """, eventId);
        return true;
    }

    @Transactional(readOnly = true)
    public Analytics analytics(UUID eventId, int days, String timezone, boolean compare) {
        if (!ALLOWED_DAYS.contains(days)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be 7, 30 or 90");
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(timezone);
        } catch (DateTimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timezone");
        }
        LocalDate first = LocalDate.now(zone).minusDays(days - 1);
        Instant from = first.atStartOfDay(zone).toInstant();
        Instant until = first.plusDays(days).atStartOfDay(zone).toInstant();

        Map<String, long[]> acc = new LinkedHashMap<>(); // views, sold, free, collected, refunded
        for (int i = 0; i < days; i++) {
            acc.put(first.plusDays(i).toString(), new long[5]);
        }
        fill(eventId, timezone, from, until, acc);
        List<Day> daily = new ArrayList<>();
        long[] sum = new long[5];
        acc.forEach((d, a) -> {
            daily.add(new Day(d, a[0], a[1], a[2], a[3], a[4], a[3] - a[4]));
            for (int i = 0; i < 5; i++) {
                sum[i] += a[i];
            }
        });
        Totals totals = totals(sum);

        Totals previous = null;
        if (compare) {
            // The window of the same length that ends exactly where this one starts (local midnight to local midnight).
            Instant prevFrom = first.minusDays(days).atStartOfDay(zone).toInstant();
            Map<String, long[]> prev = new LinkedHashMap<>();
            fill(eventId, timezone, prevFrom, from, prev);
            long[] ps = new long[5];
            prev.values().forEach(a -> {
                for (int i = 0; i < 5; i++) {
                    ps[i] += a[i];
                }
            });
            previous = totals(ps);
        }
        Long views = jdbc.queryForObject("SELECT COALESCE((SELECT view_count FROM event_views WHERE event_id = ?), 0)", Long.class, eventId);
        return new Analytics(views == null ? 0 : views, timezone, CURRENCY, Instant.now(), from, until, daily, totals, previous);
    }

    private static Totals totals(long[] a) {
        return new Totals(a[0], a[1], a[2], a[3], a[4], a[3] - a[4]);
    }

    /** Adds the three series of [from, until) into acc, keyed by local day; days not yet present are created. */
    private void fill(UUID eventId, String timezone, Instant from, Instant until, Map<String, long[]> acc) {
        Timestamp f = Timestamp.from(from);
        Timestamp u = Timestamp.from(until);
        // Collected + paid/free tickets, per confirmation day. Captured = COMPLETED, REFUND_REQUIRED (money held, refund owed) and REFUNDED
        // (history is never rewritten by a later refund). Paid tickets are the physical PURCHASE tickets of a payment with amount > 0.
        jdbc.query("""
                SELECT to_char(p.completed_at AT TIME ZONE ?, 'YYYY-MM-DD') AS day,
                       COALESCE(SUM(p.amount_cents), 0) AS collected,
                       COALESCE(SUM(CASE WHEN p.amount_cents > 0 THEN rt.n ELSE 0 END), 0) AS paid,
                       COALESCE(SUM(CASE WHEN p.amount_cents = 0 THEN rt.n ELSE 0 END), 0) AS free
                FROM payment_requests p
                JOIN (SELECT reservation_id, count(*) AS n FROM tickets
                      WHERE event_id = ? AND source = 'PURCHASE' AND reservation_id IS NOT NULL GROUP BY reservation_id) rt
                  ON rt.reservation_id = p.reservation_id
                WHERE p.status IN ('COMPLETED', 'REFUND_REQUIRED', 'REFUNDED') AND p.completed_at >= ? AND p.completed_at < ?
                GROUP BY 1
                """, rs -> {
            long[] a = acc.computeIfAbsent(rs.getString("day"), k -> new long[5]);
            a[3] += rs.getLong("collected");
            a[1] += rs.getLong("paid");
            a[2] += rs.getLong("free");
        }, timezone, eventId, f, u);
        jdbc.query("""
                SELECT to_char(p.refunded_at AT TIME ZONE ?, 'YYYY-MM-DD') AS day, COALESCE(SUM(p.amount_cents), 0) AS refunded
                FROM payment_requests p
                JOIN (SELECT DISTINCT reservation_id FROM tickets WHERE event_id = ? AND reservation_id IS NOT NULL) rt ON rt.reservation_id = p.reservation_id
                WHERE p.status = 'REFUNDED' AND p.refunded_at >= ? AND p.refunded_at < ?
                GROUP BY 1
                """, rs -> { acc.computeIfAbsent(rs.getString("day"), k -> new long[5])[4] += rs.getLong("refunded"); },
                timezone, eventId, f, u);
        jdbc.query("""
                SELECT to_char(viewed_at AT TIME ZONE ?, 'YYYY-MM-DD') AS day, count(*) AS n FROM event_view_log
                WHERE event_id = ? AND viewed_at >= ? AND viewed_at < ? GROUP BY 1
                """, rs -> { acc.computeIfAbsent(rs.getString("day"), k -> new long[5])[0] += rs.getLong("n"); },
                timezone, eventId, f, u);
    }
}
