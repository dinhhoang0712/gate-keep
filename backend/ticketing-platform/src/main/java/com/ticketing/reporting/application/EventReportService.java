package com.ticketing.reporting.application;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only reporting straight off the shared database - the tables of catalog, payment and check-in are
 * in one Postgres, so one SQL query can join what would otherwise need three services. Money is the
 * payments' own amounts (what was actually collected/returned), never recomputed from prices.
 * Authorization (may this caller see this event?) is the controller's job.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EventReportService {

    private final JdbcTemplate jdbc;

    public record TicketTypeLine(UUID ticketTypeId, String name, long priceCents, int quota, int issued, int reserved,
                                 int remaining, long refunded, long voided, long guests, long checkedIn, long revenueCents) {
    }

    /**
     * eligibleNow = tickets currently ISSUED (the only gate-eligible state); attendedEligible = those of them with at least one ACCEPTED entry;
     * noShow = eligibleNow - attendedEligible. checkedIn counts tickets ever admitted (any current status), so it can exceed attendedEligible
     * when an admitted ticket was voided/refunded/transferred afterwards. Money: see docs/design/batch-11/02-Metric-Dictionary.md.
     */
    public record Totals(long ticketsIssued, long guestTickets, long refunded, long voided, long checkedIn, long noShow,
                         long collectedCents, long refundedCents, long netRevenueCents, long couponDiscountCents,
                         long eligibleNow, long attendedEligible, long grossSalesCents, long refundRequiredCents, long refundRequiredCount) {
    }

    /** One group of payments of the event: provider x environment x status. gross/discount are only meaningful for captured statuses. */
    public record PaymentLine(String provider, String environment, String revenueClass, String status, long count, long amountCents,
                              long grossCents, long discountCents) {
    }

    /** D-05 (b): real and simulated money are never mixed in one number. All values are net (collected - refunded), VND. */
    public record RevenueSplit(long realNetCents, long simulatedNetCents, long unknownNetCents) {
    }

    public record EventReport(UUID eventId, String name, Instant generatedAt, List<TicketTypeLine> ticketTypes, Totals totals,
                              String currency, List<PaymentLine> payments, RevenueSplit revenue) {
    }

    private static final java.util.Set<String> CAPTURED = java.util.Set.of("COMPLETED", "REFUND_REQUIRED", "REFUNDED");

    static String revenueClass(String environment) {
        return switch (environment == null ? "" : environment) {
            case "VNPAY_PRODUCTION" -> "REAL";
            case "MOCK_SIMULATED", "VNPAY_SANDBOX" -> "SIMULATED";
            case "FREE" -> "NO_MONEY";
            default -> "UNKNOWN";
        };
    }

    public EventReport report(UUID eventId) {
        String name = jdbc.queryForObject("SELECT name FROM events WHERE event_id = ?", String.class, eventId);

        Map<UUID, Map<String, Long>> byType = new LinkedHashMap<>();
        jdbc.query("""
                SELECT ticket_type_id, status, source, count(*) AS n FROM tickets
                WHERE event_id = ? GROUP BY ticket_type_id, status, source
                """, rs -> {
            Map<String, Long> m = byType.computeIfAbsent(rs.getObject("ticket_type_id", UUID.class), k -> new LinkedHashMap<>());
            String key = rs.getString("status");
            m.merge(key, rs.getLong("n"), Long::sum);
            if ("GUEST".equals(rs.getString("source")) && "ISSUED".equals(key)) {
                m.merge("GUEST", rs.getLong("n"), Long::sum);
            }
        }, eventId);

        Map<UUID, Long> checkedInByType = new LinkedHashMap<>();
        jdbc.query("""
                SELECT t.ticket_type_id, count(DISTINCT c.ticket_id) AS n
                FROM checkin_records c JOIN tickets t ON t.ticket_id = c.ticket_id
                WHERE c.event_id = ? AND c.outcome = 'ACCEPTED' GROUP BY t.ticket_type_id
                """, rs -> {
            checkedInByType.put(rs.getObject("ticket_type_id", UUID.class), rs.getLong("n"));
        }, eventId);

        // Revenue per type: what the original purchases of that type actually paid (collected, not refunded).
        Map<UUID, Long> revenueByType = new LinkedHashMap<>();
        jdbc.query("""
                SELECT t.ticket_type_id, COALESCE(SUM(t.price_cents), 0) AS cents
                FROM tickets t JOIN payment_requests p ON p.reservation_id = t.reservation_id AND p.status IN ('COMPLETED', 'REFUND_REQUIRED')
                WHERE t.event_id = ? AND t.source = 'PURCHASE' GROUP BY t.ticket_type_id
                """, rs -> {
            revenueByType.put(rs.getObject("ticket_type_id", UUID.class), rs.getLong("cents"));
        }, eventId);

        List<TicketTypeLine> lines = jdbc.query("""
                SELECT ticket_type_id, name, price_cents, quota, issued_count, reserved_count FROM ticket_types
                WHERE event_id = ? ORDER BY created_at
                """, (rs, i) -> {
            UUID id = rs.getObject("ticket_type_id", UUID.class);
            Map<String, Long> c = byType.getOrDefault(id, Map.of());
            int quota = rs.getInt("quota");
            int issued = rs.getInt("issued_count");
            int reserved = rs.getInt("reserved_count");
            return new TicketTypeLine(id, rs.getString("name"), rs.getLong("price_cents"), quota, issued, reserved,
                    Math.max(0, quota - issued - reserved), c.getOrDefault("REFUNDED", 0L), c.getOrDefault("VOID", 0L),
                    c.getOrDefault("GUEST", 0L), checkedInByType.getOrDefault(id, 0L), revenueByType.getOrDefault(id, 0L));
        }, eventId);

        long eligible = lines.stream().mapToLong(l -> byType.getOrDefault(l.ticketTypeId(), Map.of()).getOrDefault("ISSUED", 0L)).sum();
        long checkedIn = lines.stream().mapToLong(TicketTypeLine::checkedIn).sum();
        Long attendedEligible = jdbc.queryForObject("""
                SELECT count(DISTINCT c.ticket_id) FROM checkin_records c JOIN tickets t ON t.ticket_id = c.ticket_id
                WHERE c.event_id = ? AND t.event_id = ? AND c.outcome = 'ACCEPTED' AND t.status = 'ISSUED'
                """, Long.class, eventId, eventId);

        // One row per payment (payment_requests.reservation_id is UNIQUE); tickets are pre-aggregated per reservation so the join cannot multiply rows.
        // Unit price and bundle size are immutable once created (ticket types are create-only), so gross = units x unit price is exact.
        List<PaymentLine> payments = new ArrayList<>();
        long gross = 0, discount = 0, collected = 0, refundedCents = 0, net = 0, obligation = 0, obligationCount = 0;
        long real = 0, simulated = 0, unknown = 0;
        for (Object[] r : jdbc.query("""
                WITH rt AS (SELECT t.reservation_id, count(*) AS n, max(tt.price_cents) AS unit, max(tt.bundle_size) AS bundle
                            FROM tickets t JOIN ticket_types tt ON tt.ticket_type_id = t.ticket_type_id
                            WHERE t.event_id = ? AND t.source = 'PURCHASE' AND t.reservation_id IS NOT NULL GROUP BY t.reservation_id)
                SELECT p.provider, p.provider_environment, p.status, count(*) AS cnt, COALESCE(SUM(p.amount_cents), 0) AS amt,
                       COALESCE(SUM((rt.n / rt.bundle) * rt.unit), 0) AS gross
                FROM payment_requests p JOIN rt ON rt.reservation_id = p.reservation_id
                GROUP BY p.provider, p.provider_environment, p.status ORDER BY 1, 2, 3
                """, (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5), rs.getLong(6)}, eventId)) {
            String status = (String) r[2];
            long cnt = (Long) r[3], amt = (Long) r[4], grs = (Long) r[5];
            String cls = revenueClass((String) r[1]);
            boolean captured = CAPTURED.contains(status);
            long disc = captured ? grs - amt : 0;
            payments.add(new PaymentLine((String) r[0], (String) r[1], cls, status, cnt, amt, captured ? grs : 0, disc));
            if (captured) {
                gross += grs;
                discount += disc;
                collected += amt;
            }
            if ("REFUNDED".equals(status)) {
                refundedCents += amt;
            }
            if ("REFUND_REQUIRED".equals(status)) {
                obligation += amt;
                obligationCount += cnt;
            }
            // Net = still held by us = COMPLETED + REFUND_REQUIRED (the latter is held money with an open refund obligation, shown separately too).
            if ("COMPLETED".equals(status) || "REFUND_REQUIRED".equals(status)) {
                net += amt;
                switch (cls) {
                    case "REAL" -> real += amt;
                    case "SIMULATED" -> simulated += amt;
                    case "UNKNOWN" -> unknown += amt;
                    default -> { }
                }
            }
        }

        Totals totals = new Totals(
                lines.stream().mapToLong(l -> l.issued()).sum(),
                lines.stream().mapToLong(TicketTypeLine::guests).sum(),
                lines.stream().mapToLong(TicketTypeLine::refunded).sum(),
                lines.stream().mapToLong(TicketTypeLine::voided).sum(),
                checkedIn,
                Math.max(0, eligible - (attendedEligible == null ? 0 : attendedEligible)),
                collected, refundedCents, net, discount,
                eligible, attendedEligible == null ? 0 : attendedEligible, gross, obligation, obligationCount);
        return new EventReport(eventId, name, Instant.now(), new ArrayList<>(lines), totals, EventAnalyticsService.CURRENCY, payments,
                new RevenueSplit(real, simulated, unknown));
    }

    /** One row per ticket that ever became real (issued, then possibly transferred/voided/refunded). */
    public void writeAttendeesCsv(UUID eventId, Writer out) {
        try {
            CsvWriter csv = new CsvWriter(out);
            csv.row(List.of("ticket_id", "ticket_type", "holder_name", "holder_email", "account_email", "status", "source",
                    "price_cents", "issued_at", "entries_used", "first_check_in_at"));
            jdbc.query("""
                    SELECT t.ticket_id, tt.name AS ticket_type, t.holder_name, t.holder_email, t.owner_email, t.status, t.source,
                           t.price_cents, t.issued_at, COALESCE(c.entries, 0) AS entries, c.first_at
                    FROM tickets t JOIN ticket_types tt ON tt.ticket_type_id = t.ticket_type_id
                    LEFT JOIN (SELECT ticket_id, count(*) AS entries, min(server_received_at) AS first_at
                               FROM checkin_records WHERE event_id = ? AND outcome = 'ACCEPTED' GROUP BY ticket_id) c ON c.ticket_id = t.ticket_id
                    WHERE t.event_id = ? AND t.status IN ('ISSUED', 'TRANSFERRED', 'VOID', 'REFUNDED')
                    ORDER BY t.issued_at, t.id
                    """, rs -> {
                try {
                    csv.row(List.of(rs.getObject("ticket_id", UUID.class), nz(rs.getString("ticket_type")), nz(rs.getString("holder_name")),
                            nz(rs.getString("holder_email")), nz(rs.getString("owner_email")), rs.getString("status"), rs.getString("source"),
                            rs.getLong("price_cents"), instant(rs.getTimestamp("issued_at")), rs.getInt("entries"), instant(rs.getTimestamp("first_at"))));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, eventId, eventId);
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One row per payment touching this event's reservations. */
    public void writePaymentsCsv(UUID eventId, Writer out) {
        try {
            CsvWriter csv = new CsvWriter(out);
            csv.row(List.of("payment_id", "reservation_id", "buyer_email", "provider", "txn_ref", "status", "amount_cents",
                    "created_at", "completed_at", "refunded_at"));
            jdbc.query("""
                    SELECT p.payment_request_id, p.reservation_id, p.provider, p.txn_ref, p.status, p.amount_cents,
                           p.created_at, p.completed_at, p.refunded_at,
                           (SELECT t.owner_email FROM tickets t WHERE t.reservation_id = p.reservation_id AND t.source = 'PURCHASE' ORDER BY t.id LIMIT 1) AS buyer
                    FROM payment_requests p
                    WHERE p.reservation_id IN (SELECT DISTINCT reservation_id FROM tickets WHERE event_id = ? AND reservation_id IS NOT NULL)
                    ORDER BY p.created_at
                    """, rs -> {
                try {
                    csv.row(List.of(rs.getObject("payment_request_id", UUID.class), rs.getObject("reservation_id", UUID.class), nz(rs.getString("buyer")),
                            nz(rs.getString("provider")), nz(rs.getString("txn_ref")), rs.getString("status"), rs.getLong("amount_cents"),
                            instant(rs.getTimestamp("created_at")), instant(rs.getTimestamp("completed_at")), instant(rs.getTimestamp("refunded_at"))));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, eventId);
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String instant(Timestamp t) {
        return t == null ? "" : t.toInstant().toString();
    }
}
