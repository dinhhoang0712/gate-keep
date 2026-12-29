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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Cross-event dashboard of the organizer space (read only). The scope is every event the caller may manage: all events for an ADMIN, the
 * events whose organizer_id equals the caller's e-mail for an ORGANIZER - the same rule as {@code ManagementAccess}, applied in SQL so
 * an aggregate can never include an event the caller could not open one by one.
 *
 * Money follows docs/design/batch-11/02-Metric-Dictionary.md and {@link EventAnalyticsService}: collected is bucketed by the payment's
 * confirmation instant, refunded by the provider-confirmed refund instant, days are the caller's local days; real and simulated money are
 * never added into one number ({@link RevenueSplit}).
 */
@Service
@RequiredArgsConstructor
public class OrganizerDashboardService {

    static final List<Integer> ALLOWED_DAYS = List.of(7, 30, 90);
    static final int TOP_EVENTS = 5;
    static final int MAX_ATTENTION = 20;
    static final int MAX_EVENT_ROWS = 50;
    /** A ticket type is "low" when 10% or less of its quota is still available. */
    static final int LOW_STOCK_PERCENT = 10;
    /** A published event that starts within this many days must already have a gate device. */
    static final int DEVICE_LEAD_DAYS = 7;

    /** (admin ? all : events owned by e-mail). Two JDBC parameters: admin flag, lower-cased owner e-mail. */
    private static final String SCOPE = "(SELECT event_id FROM events WHERE ? OR lower(organizer_id) = ?)";

    private final JdbcTemplate jdbc;

    public record EventCounts(int total, int draft, int upcoming, int live, int ended, int cancelled) {
    }

    public record Sales(long ticketsSold, long freeTickets, long collectedCents, long refundedCents, long netCents) {
    }

    public record RevenueSplit(long realNetCents, long simulatedNetCents, long unknownNetCents) {
    }

    /** Admitted / eligible tickets over the events that have ended (an event that has not happened has no attendance yet). */
    public record Attendance(int endedEvents, long eligible, long attended) {
    }

    public record Day(String date, long ticketsSold, long freeTickets, long revenueCents, long refundedCents, long netCents) {
    }

    public record TopEvent(UUID eventId, String name, long ticketsSold, long netCents) {
    }

    /**
     * kind: NO_TICKET_TYPES, DRAFT_STARTING_SOON, NO_ACTIVE_DEVICE, REFUND_REQUIRED, EMAIL_FAILED, LOW_STOCK, SOLD_OUT, LIVE_NOW.
     * severity: HIGH, MEDIUM, INFO. count = refunds owed / failed e-mails; ticketType/quota/remaining only for the two stock kinds.
     */
    public record Attention(String kind, String severity, UUID eventId, String eventName, Instant startsAt, Long count,
                            String ticketType, Integer quota, Integer remaining) {
    }

    /** phase: DRAFT, UPCOMING, LIVE, ENDED, CANCELLED. issued/reserved/quota are summed over the event's ticket types. */
    public record EventRow(UUID eventId, String name, String status, String phase, Instant startsAt, Instant endsAt, int ticketTypes,
                           long quota, long issued, long reserved, int activeDevices, long netRevenueCents) {
    }

    public record Dashboard(Instant generatedAt, String scope, String timezone, String currency, int days, Instant from, Instant until,
                            EventCounts events, Sales totals, Sales previousTotals, RevenueSplit revenue, Attendance attendance,
                            List<Day> daily, List<TopEvent> topEvents, List<Attention> attention, List<EventRow> eventRows,
                            int eventRowsLimit) {
    }

    private record Row(UUID eventId, String name, String status, String phase, Instant startsAt, Instant endsAt, int types, long quota,
                       long issued, long reserved, int devices, long refunds, long failedMail, long eligible, long attended, long net) {
    }

    private static final class Acc {
        long sold, free, collected, refunded;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(boolean admin, String ownerEmail, int days, String timezone) {
        if (!ALLOWED_DAYS.contains(days)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be 7, 30 or 90");
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(timezone);
        } catch (DateTimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timezone");
        }
        String owner = ownerEmail == null ? "" : ownerEmail.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        LocalDate first = LocalDate.now(zone).minusDays(days - 1);
        Instant from = first.atStartOfDay(zone).toInstant();
        Instant until = first.plusDays(days).atStartOfDay(zone).toInstant();
        Instant prevFrom = first.minusDays(days).atStartOfDay(zone).toInstant();

        List<Row> rows = eventRows(admin, owner);
        List<Stock> stock = stockAlerts(admin, owner);

        Map<String, Acc> daily = new LinkedHashMap<>();
        for (int i = 0; i < days; i++) {
            daily.put(first.plusDays(i).toString(), new Acc());
        }
        Map<UUID, Acc> perEvent = new LinkedHashMap<>();
        long[] split = new long[3]; // real, simulated, unknown (net inside the window)
        Acc current = new Acc();
        sales(admin, owner, timezone, from, until, daily, perEvent, split, current);
        Acc previous = new Acc();
        sales(admin, owner, timezone, prevFrom, from, null, null, new long[3], previous);

        List<Day> series = new ArrayList<>();
        daily.forEach((d, a) -> series.add(new Day(d, a.sold, a.free, a.collected, a.refunded, a.collected - a.refunded)));

        Map<UUID, String> names = new LinkedHashMap<>();
        rows.forEach(r -> names.put(r.eventId(), r.name()));
        List<TopEvent> top = perEvent.entrySet().stream()
                .filter(e -> e.getValue().collected - e.getValue().refunded > 0)
                .sorted(Comparator.comparingLong((Map.Entry<UUID, Acc> e) -> e.getValue().collected - e.getValue().refunded).reversed())
                .limit(TOP_EVENTS)
                .map(e -> new TopEvent(e.getKey(), names.getOrDefault(e.getKey(), ""), e.getValue().sold, e.getValue().collected - e.getValue().refunded))
                .toList();

        int draft = 0, upcoming = 0, live = 0, ended = 0, cancelled = 0;
        long eligible = 0, attended = 0;
        int endedEvents = 0;
        for (Row r : rows) {
            switch (r.phase()) {
                case "DRAFT" -> draft++;
                case "UPCOMING" -> upcoming++;
                case "LIVE" -> live++;
                case "ENDED" -> {
                    ended++;
                    endedEvents++;
                    eligible += r.eligible();
                    attended += r.attended();
                }
                default -> cancelled++;
            }
        }

        List<EventRow> table = rows.stream().sorted(ROW_ORDER).limit(MAX_EVENT_ROWS)
                .map(r -> new EventRow(r.eventId(), r.name(), r.status(), r.phase(), r.startsAt(), r.endsAt(), r.types(), r.quota(),
                        r.issued(), r.reserved(), r.devices(), r.net()))
                .toList();

        return new Dashboard(now, admin ? "ALL" : "OWN", timezone, EventAnalyticsService.CURRENCY, days, from, until,
                new EventCounts(rows.size(), draft, upcoming, live, ended, cancelled),
                totals(current), totals(previous), new RevenueSplit(split[0], split[1], split[2]),
                new Attendance(endedEvents, eligible, attended), series, top, attention(rows, stock, now), table, MAX_EVENT_ROWS);
    }

    private static Sales totals(Acc a) {
        return new Sales(a.sold, a.free, a.collected, a.refunded, a.collected - a.refunded);
    }

    private static final Map<String, Integer> PHASE_RANK = Map.of("LIVE", 0, "UPCOMING", 1, "DRAFT", 2, "ENDED", 3, "CANCELLED", 4);

    /** Live first, then what is coming (soonest first), then drafts, then the past (latest first). */
    private static final Comparator<Row> ROW_ORDER = Comparator
            .comparingInt((Row r) -> PHASE_RANK.getOrDefault(r.phase(), 9))
            .thenComparing((Row r) -> {
                boolean past = "ENDED".equals(r.phase()) || "CANCELLED".equals(r.phase());
                long t = r.startsAt().toEpochMilli();
                return past ? -t : t;
            })
            .thenComparing(Row::eventId);

    // ---------------------------------------------------------------- attention list

    private record Stock(UUID eventId, String eventName, Instant startsAt, String ticketType, int quota, int remaining) {
    }

    private List<Attention> attention(List<Row> rows, List<Stock> stock, Instant now) {
        List<Attention> out = new ArrayList<>();
        Instant deviceHorizon = now.plus(java.time.Duration.ofDays(DEVICE_LEAD_DAYS));
        for (Row r : rows) {
            boolean open = r.endsAt().isAfter(now);
            boolean running = "UPCOMING".equals(r.phase()) || "LIVE".equals(r.phase());
            if (("DRAFT".equals(r.phase()) && open || running) && r.types() == 0) {
                out.add(item("NO_TICKET_TYPES", running ? "HIGH" : "MEDIUM", r, null));
            }
            if ("DRAFT".equals(r.phase()) && open && r.startsAt().isBefore(deviceHorizon)) {
                out.add(item("DRAFT_STARTING_SOON", "MEDIUM", r, null));
            }
            if ("LIVE".equals(r.phase()) && r.devices() == 0
                    || "UPCOMING".equals(r.phase()) && r.types() > 0 && r.devices() == 0 && r.startsAt().isBefore(deviceHorizon)) {
                out.add(item("NO_ACTIVE_DEVICE", "LIVE".equals(r.phase()) ? "HIGH" : "MEDIUM", r, null));
            }
            if (r.refunds() > 0 && !"DRAFT".equals(r.phase())) {
                out.add(item("REFUND_REQUIRED", "HIGH", r, r.refunds()));
            }
            if (r.failedMail() > 0 && running) {
                out.add(item("EMAIL_FAILED", "MEDIUM", r, r.failedMail()));
            }
            if ("LIVE".equals(r.phase())) {
                out.add(item("LIVE_NOW", "INFO", r, null));
            }
        }
        for (Stock s : stock) {
            out.add(new Attention(s.remaining() == 0 ? "SOLD_OUT" : "LOW_STOCK", s.remaining() == 0 ? "INFO" : "MEDIUM", s.eventId(),
                    s.eventName(), s.startsAt(), null, s.ticketType(), s.quota(), s.remaining()));
        }
        Map<String, Integer> rank = Map.of("HIGH", 0, "MEDIUM", 1, "INFO", 2);
        out.sort(Comparator.comparingInt((Attention a) -> rank.get(a.severity())).thenComparing(Attention::startsAt).thenComparing(Attention::kind));
        return out.size() > MAX_ATTENTION ? new ArrayList<>(out.subList(0, MAX_ATTENTION)) : out;
    }

    private static Attention item(String kind, String severity, Row r, Long count) {
        return new Attention(kind, severity, r.eventId(), r.name(), r.startsAt(), count, null, null, null);
    }

    // ---------------------------------------------------------------- queries

    private List<Stock> stockAlerts(boolean admin, String owner) {
        return jdbc.query("""
                SELECT e.event_id, e.name, e.starts_at, tt.name AS type_name, tt.quota,
                       GREATEST(0, tt.quota - tt.issued_count - tt.reserved_count) AS remaining
                FROM ticket_types tt JOIN events e ON e.event_id = tt.event_id
                WHERE e.event_id IN %s AND e.status = 'PUBLISHED' AND e.ends_at > now() AND tt.quota > 0
                  AND (tt.quota - tt.issued_count - tt.reserved_count) * 100 <= tt.quota * %d
                ORDER BY e.starts_at, tt.created_at
                """.formatted(SCOPE, LOW_STOCK_PERCENT),
                (rs, i) -> new Stock(rs.getObject("event_id", UUID.class), rs.getString("name"), rs.getTimestamp("starts_at").toInstant(),
                        rs.getString("type_name"), rs.getInt("quota"), rs.getInt("remaining")),
                admin, owner);
    }

    private List<Row> eventRows(boolean admin, String owner) {
        // Every aggregate is restricted to the scoped events first, then joined once per event (no row multiplication).
        String sql = """
                SELECT e.event_id, e.name, e.status, e.starts_at, e.ends_at,
                       CASE WHEN e.status = 'CANCELLED' THEN 'CANCELLED'
                            WHEN e.status = 'DRAFT' THEN 'DRAFT'
                            WHEN e.status = 'COMPLETED' OR e.ends_at <= now() THEN 'ENDED'
                            WHEN e.starts_at <= now() THEN 'LIVE'
                            ELSE 'UPCOMING' END AS phase,
                       COALESCE(tt.types, 0) AS types, COALESCE(tt.quota, 0) AS quota, COALESCE(tt.issued, 0) AS issued,
                       COALESCE(tt.reserved, 0) AS reserved,
                       (SELECT count(*) FROM checkin_devices d
                         WHERE d.status = 'ACTIVE' AND (d.event_id = e.event_id OR d.event_id IS NULL)) AS devices,
                       COALESCE(rf.n, 0) AS refunds, COALESCE(nf.n, 0) AS failed_mail,
                       COALESCE(att.eligible, 0) AS eligible, COALESCE(att.attended, 0) AS attended, COALESCE(nt.cents, 0) AS net
                FROM events e
                LEFT JOIN (SELECT event_id, count(*) AS types, sum(quota) AS quota, sum(issued_count) AS issued, sum(reserved_count) AS reserved
                           FROM ticket_types WHERE event_id IN %1$s GROUP BY event_id) tt ON tt.event_id = e.event_id
                LEFT JOIN (SELECT x.event_id, count(*) AS n
                           FROM payment_requests p
                           JOIN (SELECT DISTINCT reservation_id, event_id FROM tickets
                                 WHERE reservation_id IS NOT NULL AND event_id IN %1$s) x ON x.reservation_id = p.reservation_id
                           WHERE p.status = 'REFUND_REQUIRED' GROUP BY x.event_id) rf ON rf.event_id = e.event_id
                LEFT JOIN (SELECT event_id, count(*) AS n FROM notification_deliveries
                           WHERE status IN ('FAILED', 'UNKNOWN') AND event_id IN %1$s GROUP BY event_id) nf ON nf.event_id = e.event_id
                LEFT JOIN (SELECT t.event_id, count(*) AS eligible,
                                  count(*) FILTER (WHERE EXISTS (SELECT 1 FROM checkin_records c
                                                                 WHERE c.ticket_id = t.ticket_id AND c.outcome = 'ACCEPTED')) AS attended
                           FROM tickets t WHERE t.status = 'ISSUED' AND t.event_id IN %1$s GROUP BY t.event_id) att ON att.event_id = e.event_id
                LEFT JOIN (SELECT x.event_id, COALESCE(SUM(p.amount_cents), 0) AS cents
                           FROM payment_requests p
                           JOIN (SELECT DISTINCT reservation_id, event_id FROM tickets
                                 WHERE source = 'PURCHASE' AND reservation_id IS NOT NULL AND event_id IN %1$s) x ON x.reservation_id = p.reservation_id
                           WHERE p.status IN ('COMPLETED', 'REFUND_REQUIRED') GROUP BY x.event_id) nt ON nt.event_id = e.event_id
                WHERE e.event_id IN %1$s
                """.formatted(SCOPE);
        // Six scope placeholders (tt, rf, nf, at, nt and the outer WHERE) in textual order, two parameters each.
        Object[] args = new Object[12];
        for (int i = 0; i < 6; i++) {
            args[2 * i] = admin;
            args[2 * i + 1] = owner;
        }
        return jdbc.query(sql, (rs, i) -> new Row(rs.getObject("event_id", UUID.class), rs.getString("name"), rs.getString("status"),
                rs.getString("phase"), rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant(), rs.getInt("types"),
                rs.getLong("quota"), rs.getLong("issued"), rs.getLong("reserved"), rs.getInt("devices"), rs.getLong("refunds"),
                rs.getLong("failed_mail"), rs.getLong("eligible"), rs.getLong("attended"), rs.getLong("net")), args);
    }

    /**
     * Adds the payments confirmed (and the refunds confirmed) in [from, until) into {@code total}, and - when given - the per-day, per-event and
     * per-revenue-class accumulators. A payment is counted once: payment_requests.reservation_id is UNIQUE and the ticket join is pre-aggregated
     * per (reservation, event).
     */
    private void sales(boolean admin, String owner, String timezone, Instant from, Instant until, Map<String, Acc> daily,
                       Map<UUID, Acc> perEvent, long[] split, Acc total) {
        Timestamp f = Timestamp.from(from);
        Timestamp u = Timestamp.from(until);
        jdbc.query("""
                SELECT to_char(p.completed_at AT TIME ZONE ?, 'YYYY-MM-DD') AS day, rt.event_id, p.provider_environment AS env,
                       COALESCE(SUM(p.amount_cents), 0) AS collected,
                       COALESCE(SUM(CASE WHEN p.amount_cents > 0 THEN rt.n ELSE 0 END), 0) AS paid,
                       COALESCE(SUM(CASE WHEN p.amount_cents = 0 THEN rt.n ELSE 0 END), 0) AS free
                FROM payment_requests p
                JOIN (SELECT reservation_id, event_id, count(*) AS n FROM tickets
                      WHERE source = 'PURCHASE' AND reservation_id IS NOT NULL AND event_id IN %s
                      GROUP BY reservation_id, event_id) rt ON rt.reservation_id = p.reservation_id
                WHERE p.status IN ('COMPLETED', 'REFUND_REQUIRED', 'REFUNDED') AND p.completed_at >= ? AND p.completed_at < ?
                GROUP BY 1, 2, 3
                """.formatted(SCOPE), rs -> {
            long collected = rs.getLong("collected"), paid = rs.getLong("paid"), free = rs.getLong("free");
            total.collected += collected;
            total.sold += paid;
            total.free += free;
            if (daily != null) {
                Acc d = daily.computeIfAbsent(rs.getString("day"), k -> new Acc());
                d.collected += collected;
                d.sold += paid;
                d.free += free;
                Acc e = perEvent.computeIfAbsent(rs.getObject("event_id", UUID.class), k -> new Acc());
                e.collected += collected;
                e.sold += paid;
                split[classIndex(rs.getString("env"))] += collected;
            }
        }, timezone, admin, owner, f, u);
        jdbc.query("""
                SELECT to_char(p.refunded_at AT TIME ZONE ?, 'YYYY-MM-DD') AS day, rt.event_id, p.provider_environment AS env,
                       COALESCE(SUM(p.amount_cents), 0) AS refunded
                FROM payment_requests p
                JOIN (SELECT DISTINCT reservation_id, event_id FROM tickets
                      WHERE reservation_id IS NOT NULL AND event_id IN %s) rt ON rt.reservation_id = p.reservation_id
                WHERE p.status = 'REFUNDED' AND p.refunded_at >= ? AND p.refunded_at < ?
                GROUP BY 1, 2, 3
                """.formatted(SCOPE), rs -> {
            long refunded = rs.getLong("refunded");
            total.refunded += refunded;
            if (daily != null) {
                daily.computeIfAbsent(rs.getString("day"), k -> new Acc()).refunded += refunded;
                perEvent.computeIfAbsent(rs.getObject("event_id", UUID.class), k -> new Acc()).refunded += refunded;
                split[classIndex(rs.getString("env"))] -= refunded;
            }
        }, timezone, admin, owner, f, u);
    }

    /** 0 = real, 1 = simulated, 2 = unknown; FREE (no money) is added to the unknown bucket as 0 and never changes it. */
    private static int classIndex(String environment) {
        return switch (EventReportService.revenueClass(environment)) {
            case "REAL" -> 0;
            case "SIMULATED" -> 1;
            default -> 2;
        };
    }
}
