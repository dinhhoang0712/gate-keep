package com.ticketing;

import com.ticketing.reporting.application.OrganizerDashboardService;
import com.ticketing.reporting.application.OrganizerDashboardService.Attention;
import com.ticketing.reporting.application.OrganizerDashboardService.Dashboard;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Organizer dashboard on an isolated PostgreSQL (no Kafka, no Spring context). Two organizers own events; the dashboard of one must never contain
 * the other's numbers, an ADMIN sees both, and every figure is compared with a hand-computed constant.
 *
 * Organizer A (a@org.test):
 *   LIVE      started 1h ago, one type quota 10 (sold 6 incl. 1 refunded), NO active device
 *             R1 MOCK_SIMULATED COMPLETED 200000 (2 tickets), R2 VNPAY_PRODUCTION COMPLETED 100000 (1 ticket), R3 FREE 0 (1 ticket),
 *             R4 VNPAY_SANDBOX REFUNDED 100000 (1 ticket)
 *   SOON      published, starts in 3 days, NO ticket type
 *   DRAFT     starts in 2 days
 *   ENDED     ended 9 days ago, 2 issued tickets, 1 attended; R5 VNPAY_SANDBOX REFUND_REQUIRED 50000 (1 ticket, window: 5 days ago)
 * Organizer B (b@org.test): UPCOMING event, one type, R6 MOCK_SIMULATED COMPLETED 300000.
 */
class OrganizerDashboardIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    static JdbcTemplate jdbc;
    static OrganizerDashboardService service;

    static final String A = "a@org.test";
    static final String B = "b@org.test";
    static UUID live, soon, draft, ended, bEvent;

    @BeforeAll
    static void start() {
        pg.start();
        Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
        service = new OrganizerDashboardService(jdbc);
        seed();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    static Timestamp at(long hours) {
        return Timestamp.from(Instant.now().plus(hours, ChronoUnit.HOURS));
    }

    static UUID event(String name, String status, String organizer, long startsInHours, long endsInHours) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO events(event_id, name, venue, starts_at, ends_at, status, organizer_id) VALUES (?,?,?,?,?,?,?)",
                id, name, "Venue", at(startsInHours), at(endsInHours), status, organizer);
        return id;
    }

    static UUID type(UUID ev, String name, int quota, int issued, int reserved) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO ticket_types(ticket_type_id, event_id, name, price_cents, quota, issued_count, reserved_count, valid_from, valid_until, bundle_size)"
                + " VALUES (?,?,?,?,?,?,?,?,?,1)", id, ev, name, 100_000, quota, issued, reserved, at(-24 * 30), at(24 * 30));
        return id;
    }

    static UUID ticket(UUID ev, UUID type, UUID reservation, String status, String source, long price) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tickets(ticket_id, ticket_type_id, event_id, holder_name, holder_email, status, reservation_id, issued_at, valid_from, valid_until,
                                    source, price_cents, owner_email, root_ticket_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, type, ev, "Holder", "khach@example.com", status, reservation,
                "ISSUED".equals(status) || "REFUNDED".equals(status) || "VOID".equals(status) ? at(-1) : null, at(-24 * 30), at(24 * 30), source, price, "khach@example.com", id);
        return id;
    }

    static void payment(UUID reservation, String provider, String env, String status, long amount, Instant completedAt, Instant refundedAt) {
        boolean vnpay = "VNPAY".equals(provider);
        jdbc.update("""
                INSERT INTO payment_requests(payment_request_id, reservation_id, amount_cents, status, provider, provider_environment, txn_ref, provider_created_at,
                                             pay_expires_at, completed_at, refunded_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), reservation, amount, status, provider, env, vnpay ? "TXN" + reservation.toString().substring(0, 8) : null,
                vnpay ? "20261201000000" : null, vnpay ? at(24) : null, completedAt == null ? null : Timestamp.from(completedAt),
                refundedAt == null ? null : Timestamp.from(refundedAt));
    }

    static void seed() {
        Instant hourAgo = Instant.now().minus(1, ChronoUnit.HOURS);

        live = event("A live", "PUBLISHED", A, -1, 5);
        UUID liveType = type(live, "Standard", 10, 6, 0);
        UUID r1 = UUID.randomUUID(), r2 = UUID.randomUUID(), r3 = UUID.randomUUID(), r4 = UUID.randomUUID();
        ticket(live, liveType, r1, "ISSUED", "PURCHASE", 100_000);
        ticket(live, liveType, r1, "ISSUED", "PURCHASE", 100_000);
        payment(r1, "MOCK", "MOCK_SIMULATED", "COMPLETED", 200_000, hourAgo, null);
        ticket(live, liveType, r2, "ISSUED", "PURCHASE", 100_000);
        payment(r2, "VNPAY", "VNPAY_PRODUCTION", "COMPLETED", 100_000, hourAgo.minusSeconds(60), null);
        ticket(live, liveType, r3, "ISSUED", "PURCHASE", 0);
        payment(r3, "FREE", "FREE", "COMPLETED", 0, hourAgo.minusSeconds(120), null);
        ticket(live, liveType, r4, "REFUNDED", "PURCHASE", 100_000);
        payment(r4, "VNPAY", "VNPAY_SANDBOX", "REFUNDED", 100_000, hourAgo.minus(3, ChronoUnit.HOURS), hourAgo.plusSeconds(1800));

        soon = event("A soon", "PUBLISHED", A, 72, 74);
        draft = event("A draft", "DRAFT", A, 48, 50);

        ended = event("A ended", "PUBLISHED", A, -24 * 10, -24 * 9);
        UUID endedType = type(ended, "Standard", 10, 3, 0);
        UUID r5 = UUID.randomUUID();
        UUID attended = ticket(ended, endedType, null, "ISSUED", "GUEST", 0);
        ticket(ended, endedType, null, "ISSUED", "GUEST", 0);
        ticket(ended, endedType, r5, "VOID", "PURCHASE", 50_000);
        payment(r5, "VNPAY", "VNPAY_SANDBOX", "REFUND_REQUIRED", 50_000, Instant.now().minus(5, ChronoUnit.DAYS), null);
        UUID device = UUID.randomUUID();
        jdbc.update("INSERT INTO checkin_devices(device_id, label, event_id, api_key_hash) VALUES (?,?,?,?)", device, "Gate", ended, UUID.randomUUID().toString());
        jdbc.update("""
                INSERT INTO checkin_records(ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome, entry_no)
                VALUES (?,?,?,?,?,?,'ACCEPTED',1)
                """, attended, ended, device, UUID.randomUUID(), at(-24 * 10), at(-24 * 10));

        bEvent = event("B upcoming", "PUBLISHED", B, 24, 26);
        UUID bType = type(bEvent, "Standard", 100, 3, 0);
        UUID r6 = UUID.randomUUID();
        ticket(bEvent, bType, r6, "ISSUED", "PURCHASE", 300_000);
        payment(r6, "MOCK", "MOCK_SIMULATED", "COMPLETED", 300_000, hourAgo, null);
    }

    static List<String> kinds(Dashboard d, UUID eventId) {
        return d.attention().stream().filter(a -> a.eventId().equals(eventId)).map(Attention::kind).sorted().toList();
    }

    @Test
    void organizerSeesOnlyOwnEventsAndMoneyNeverMixesRealAndSimulated() {
        Dashboard d = service.dashboard(false, A, 30, "Asia/Ho_Chi_Minh");

        assertThat(d.scope()).isEqualTo("OWN");
        assertThat(d.events().total()).isEqualTo(4);
        assertThat(d.events().live()).isEqualTo(1);
        assertThat(d.events().upcoming()).isEqualTo(1);
        assertThat(d.events().draft()).isEqualTo(1);
        assertThat(d.events().ended()).isEqualTo(1);
        assertThat(d.eventRows()).extracting(r -> r.eventId()).containsExactly(live, soon, draft, ended).doesNotContain(bEvent);

        // collected 200000 + 100000 + 0 + 100000 (the refunded one was confirmed 3h ago), refunded 100000, R5 (REFUND_REQUIRED) held 50000
        assertThat(d.totals().collectedCents()).isEqualTo(450_000);
        assertThat(d.totals().refundedCents()).isEqualTo(100_000);
        assertThat(d.totals().netCents()).isEqualTo(350_000);
        assertThat(d.totals().ticketsSold()).isEqualTo(4 + 1); // r1 x2, r2, r4 and the VOID ticket of R5
        assertThat(d.totals().freeTickets()).isEqualTo(1);
        // real 100000; simulated 200000 + 100000 - 100000 + 50000 (sandbox); nothing unknown
        assertThat(d.revenue().realNetCents()).isEqualTo(100_000);
        assertThat(d.revenue().simulatedNetCents()).isEqualTo(250_000);
        assertThat(d.revenue().unknownNetCents()).isZero();
        assertThat(d.daily()).hasSize(30);
        assertThat(d.daily().stream().mapToLong(x -> x.revenueCents()).sum()).isEqualTo(d.totals().collectedCents());
        assertThat(d.daily().stream().mapToLong(x -> x.refundedCents()).sum()).isEqualTo(d.totals().refundedCents());
        assertThat(d.previousTotals().collectedCents()).isZero();

        assertThat(d.topEvents()).extracting(t -> t.eventId()).containsExactly(live, ended);
        assertThat(d.topEvents().get(0).netCents()).isEqualTo(300_000);
        assertThat(d.topEvents().get(1).netCents()).isEqualTo(50_000);

        // attendance counts ended events only: 2 ISSUED tickets, 1 admitted
        assertThat(d.attendance().endedEvents()).isEqualTo(1);
        assertThat(d.attendance().eligible()).isEqualTo(2);
        assertThat(d.attendance().attended()).isEqualTo(1);
    }

    @Test
    void attentionListNamesWhatNeedsActionPerEvent() {
        Dashboard d = service.dashboard(false, A, 30, "Asia/Ho_Chi_Minh");

        assertThat(kinds(d, live)).containsExactly("LIVE_NOW", "NO_ACTIVE_DEVICE");
        assertThat(kinds(d, soon)).containsExactly("NO_TICKET_TYPES");
        assertThat(kinds(d, draft)).containsExactly("DRAFT_STARTING_SOON", "NO_TICKET_TYPES");
        assertThat(kinds(d, ended)).containsExactly("REFUND_REQUIRED");
        assertThat(d.attention().stream().filter(a -> a.kind().equals("REFUND_REQUIRED")).findFirst().orElseThrow().count()).isEqualTo(1);
        // HIGH first
        assertThat(d.attention().get(0).severity()).isEqualTo("HIGH");
        assertThat(d.attention()).extracting(a -> a.severity()).isSortedAccordingTo(
                java.util.Comparator.comparingInt(s -> List.of("HIGH", "MEDIUM", "INFO").indexOf(s)));
    }

    @Test
    void lowStockSoldOutAndEmailFailuresAreReported() {
        UUID e = event("Stock", "PUBLISHED", "stock@org.test", 24, 26);
        type(e, "Almost gone", 100, 95, 0);
        type(e, "Gone", 10, 8, 2);
        type(e, "Plenty", 100, 10, 0);
        jdbc.update("""
                INSERT INTO notification_deliveries(delivery_id, dedup_key, notification_type, recipient_email, event_id, status, next_attempt_at)
                VALUES (?,?,?,?,?,'FAILED', now())
                """, UUID.randomUUID(), "k-" + UUID.randomUUID(), "TICKET_ISSUED", "x@example.com", e);

        Dashboard d = service.dashboard(false, "stock@org.test", 7, "Asia/Ho_Chi_Minh");
        List<Attention> mine = d.attention().stream().filter(a -> a.eventId().equals(e)).toList();
        assertThat(mine).extracting(Attention::kind).containsExactlyInAnyOrder("LOW_STOCK", "SOLD_OUT", "EMAIL_FAILED", "NO_ACTIVE_DEVICE");
        Attention low = mine.stream().filter(a -> a.kind().equals("LOW_STOCK")).findFirst().orElseThrow();
        assertThat(low.ticketType()).isEqualTo("Almost gone");
        assertThat(low.remaining()).isEqualTo(5);
        assertThat(low.quota()).isEqualTo(100);
        assertThat(mine.stream().filter(a -> a.kind().equals("SOLD_OUT")).findFirst().orElseThrow().remaining()).isZero();
        assertThat(mine.stream().filter(a -> a.kind().equals("EMAIL_FAILED")).findFirst().orElseThrow().count()).isEqualTo(1);
    }

    @Test
    void adminSeesEveryOrganizersEventsAndAnotherOrganizerSeesNothingOfA() {
        Dashboard admin = service.dashboard(true, "admin@x.test", 30, "Asia/Ho_Chi_Minh");
        assertThat(admin.scope()).isEqualTo("ALL");
        assertThat(admin.eventRows()).extracting(r -> r.eventId()).contains(live, soon, draft, ended, bEvent);
        assertThat(admin.totals().collectedCents()).isGreaterThanOrEqualTo(450_000 + 300_000);

        Dashboard b = service.dashboard(false, B.toUpperCase(), 30, "Asia/Ho_Chi_Minh"); // e-mail comparison is case-insensitive
        assertThat(b.eventRows()).extracting(r -> r.eventId()).containsExactly(bEvent);
        assertThat(b.totals().collectedCents()).isEqualTo(300_000);
        assertThat(b.topEvents()).extracting(t -> t.eventId()).containsExactly(bEvent);

        Dashboard nobody = service.dashboard(false, "nobody@org.test", 30, "Asia/Ho_Chi_Minh");
        assertThat(nobody.events().total()).isZero();
        assertThat(nobody.eventRows()).isEmpty();
        assertThat(nobody.attention()).isEmpty();
        assertThat(nobody.totals().collectedCents()).isZero();
        assertThat(nobody.daily()).hasSize(30);
    }

    @Test
    void invalidParametersAreRejected() {
        assertThatThrownBy(() -> service.dashboard(false, A, 14, "Asia/Ho_Chi_Minh")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.dashboard(false, A, 7, "Mars/Base")).isInstanceOf(ResponseStatusException.class);
    }
}
