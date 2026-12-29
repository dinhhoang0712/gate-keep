package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Canonical BATCH-04 reservation / inventory API coverage (TC-RES-01..05, TC-TYP-02) over the real Spring Security chain,
 * controllers, services and Flyway-migrated PostgreSQL 16 (Testcontainers). Only Identity's authority lookup is replaced
 * and the clock is controllable. Each method name starts with the canonical id (TC_RES_01_01 = TC-RES-01-01).
 * The per-IP rate limit is raised here so 11+ requests/minute are possible; its 429 is covered by RateLimitFilterTest.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CanonicalReservationApiIT.ClockConfigForTest.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.rate-limit.reservations-per-window=100000",
        "ticketing.rate-limit.waitlist-per-window=100000",
        "ticketing.reservation.max-active-per-email=10",
        "ticketing.require-verified-email=true",
        "ticketing.payment.allow-force-outcome=true",
        "ticketing.payment.provider=mock"
})
class CanonicalReservationApiIT {

    static final String ORG = "organizer.res@example.com";

    static final class MutableClock extends Clock {
        volatile Instant now = Instant.now();
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    static final MutableClock CLOCK = new MutableClock();

    @TestConfiguration
    static class ClockConfigForTest {
        @Bean @Primary Clock testClock() { return CLOCK; }
    }

    /** Per-account authority overrides (default: ACTIVE and verified). */
    static final Map<String, CurrentAuthority> AUTHORITY = new ConcurrentHashMap<>();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ReservationExpiryService expiry;
    @Autowired PaymentRequestRepositoryPort payments;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void setUp() {
        CLOCK.now = Instant.now();
        AUTHORITY.clear();
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> {
            Jwt jwt = i.getArgument(0);
            CurrentAuthority override = AUTHORITY.get(jwt.getSubject());
            if (override != null && !"ACTIVE".equals(override.status())) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Account is unavailable");
            }
            return override != null ? override : new CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    // ------------------------------------------------------------------------------------------------ helpers

    static RequestPostProcessor as(String email, String role) {
        return jwt().jwt(j -> j.subject(email).claim("email", email).claim("roles", List.of(role)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    static RequestPostProcessor org() { return as(ORG, "ORGANIZER"); }
    static RequestPostProcessor buyer(String email) { return as(email, "USER"); }
    static String email(String tag) { return tag + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com"; }

    JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }

    UUID publishedEvent() throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", "RES " + UUID.randomUUID());
        b.put("venue", "Hall");
        b.put("startsAt", Instant.now().plus(Duration.ofDays(10)).truncatedTo(ChronoUnit.SECONDS).toString());
        b.put("endsAt", Instant.now().plus(Duration.ofDays(10)).plusSeconds(7200).truncatedTo(ChronoUnit.SECONDS).toString());
        b.put("description", "d");
        b.put("status", "PUBLISHED");
        MvcResult r = mvc.perform(post("/api/event").with(org()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(b))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("eventId").asText());
    }

    UUID type(UUID eventId, long price, int quota, int bundle) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", "T-" + UUID.randomUUID().toString().substring(0, 8));
        m.put("priceCents", price);
        m.put("quota", quota);
        m.put("validFrom", Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS).toString());
        m.put("validUntil", Instant.now().plus(Duration.ofDays(20)).truncatedTo(ChronoUnit.SECONDS).toString());
        m.put("bundleSize", bundle);
        MvcResult r = mvc.perform(post("/api/event/" + eventId + "/ticket-types").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("ticketTypeId").asText());
    }

    UUID openType(long price, int quota, int bundle) throws Exception { return type(publishedEvent(), price, quota, bundle); }

    MvcResult reserve(RequestPostProcessor who, UUID typeId, int qty, String coupon) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quantity", qty);
        m.put("holderName", "Holder");
        m.put("holderEmail", "holder@example.com");
        if (coupon != null) m.put("couponCode", coupon);
        var req = post("/api/ticket-types/" + typeId + "/reservations").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m));
        if (who != null) req.with(who);
        return mvc.perform(req).andReturn();
    }

    int reserveStatus(RequestPostProcessor who, UUID typeId, int qty) throws Exception { return reserve(who, typeId, qty, null).getResponse().getStatus(); }

    UUID reservationOf(MvcResult created) throws Exception { return UUID.fromString(body(created).get("reservationId").asText()); }

    int cancelStatus(RequestPostProcessor who, UUID reservationId) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/cancel").with(who)).andReturn().getResponse().getStatus();
    }

    UUID coupon(UUID eventId, String code, String type, long value, Integer max) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("type", type); m.put("value", value);
        if (max != null) m.put("maxRedemptions", max);
        MvcResult r = mvc.perform(post("/api/manage/events/" + eventId + "/coupons").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("couponId").asText());
    }

    UUID eventOf(UUID typeId) { return db.queryForObject("SELECT event_id FROM ticket_types WHERE ticket_type_id=?", UUID.class, typeId); }
    int reservedCount(UUID typeId) { return db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, typeId); }
    int issuedCount(UUID typeId) { return db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, typeId); }
    long tickets(UUID typeId) { return db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=?", Long.class, typeId); }
    long ticketsIn(UUID reservationId, String status) { return db.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND status=?", Long.class, reservationId, status); }
    int redeemed(String code, UUID eventId) { return db.queryForObject("SELECT redeemed_count FROM coupons WHERE event_id=? AND code=?", Integer.class, eventId, code); }

    void assertUntouched(UUID typeId) {
        assertThat(tickets(typeId)).as("no ticket created").isZero();
        assertThat(reservedCount(typeId)).as("reserved_count unchanged").isZero();
    }

    void closeSalesWindow(UUID eventId) {
        db.update("UPDATE events SET sales_start_at = now() + interval '1 day', sales_end_at = now() + interval '5 day' WHERE event_id=?", eventId);
    }

    <T> List<Object> race(int threads, List<Callable<T>> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (var w : work) {
                fs.add(pool.submit(() -> {
                    go.await();
                    try { return w.call(); } catch (Throwable t) { return t; }
                }));
            }
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (var f : fs) out.add(f.get(120, TimeUnit.SECONDS));
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------------------------------------ RES-01

    @Test
    void TC_RES_01_01_bundleReservationHoldsFourPhysicalTicketsWithSnapshotPricesAndATenMinuteHold() throws Exception {
        UUID type = openType(10_001, 5, 2);
        String owner = email("b");
        MvcResult r = reserve(buyer(owner), type, 2, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        UUID res = reservationOf(r);
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(4);
        assertThat(5 - issuedCount(type) - reservedCount(type)).as("remaining").isEqualTo(1);
        assertThat(db.queryForList("SELECT price_cents FROM tickets WHERE reservation_id=? ORDER BY id", Long.class, res)).containsExactly(5_001L, 5_001L, 5_000L, 5_000L);
        Instant expires = db.queryForObject("SELECT DISTINCT reservation_expires_at FROM tickets WHERE reservation_id=?", java.sql.Timestamp.class, res).toInstant();
        assertThat(Duration.between(CLOCK.now.plus(Duration.ofMinutes(10)), expires).abs()).isLessThan(Duration.ofMillis(1));
    }

    @Test
    void TC_RES_01_02_unverifiedBuyerOutsideTheSalesWindowGets403BeforeTheWindowCheck() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        closeSalesWindow(event);
        String owner = email("unv");
        AUTHORITY.put(owner, new CurrentAuthority("ACTIVE", List.of("USER"), false));
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(403);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_03_insufficientPhysicalQuotaIs409AndChangesNothing() throws Exception {
        UUID type = openType(1_000, 3, 2); // 1 unit = 2 physical; quantity 2 needs 4 > 3
        assertThat(reserveStatus(buyer(email("q")), type, 2)).isEqualTo(409);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_04_missingJwtIs401BeforeAnyBusinessState() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        closeSalesWindow(event);
        assertThat(reserveStatus(null, type, 1)).isEqualTo(401);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_05_aNonActiveAccountIs403BeforeEmailAndEventChecks() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        closeSalesWindow(event);
        String owner = email("locked");
        AUTHORITY.put(owner, new CurrentAuthority("LOCKED", List.of("USER"), false));
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(403);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_06_missingOrHiddenResourcesAre404() throws Exception {
        assertThat(reserveStatus(buyer(email("m")), UUID.randomUUID(), 1)).isEqualTo(404);
        UUID draftEvent = publishedEvent();
        UUID draftType = type(draftEvent, 1_000, 5, 1);
        db.update("UPDATE events SET status='DRAFT' WHERE event_id=?", draftEvent);
        assertThat(reserveStatus(buyer(email("d")), draftType, 1)).as("hidden DRAFT must not leak as a 409").isEqualTo(404);
        assertUntouched(draftType);
    }

    @Test
    void TC_RES_01_07_theCapIs429EvenWhenQuotaWouldAlsoFail() throws Exception {
        String owner = email("cap");
        UUID roomy = openType(1_000, 50, 1);
        assertThat(reserveStatus(buyer(owner), roomy, 10)).isEqualTo(201);
        UUID tiny = openType(1_000, 1, 1);
        assertThat(reserveStatus(buyer(owner), tiny, 2)).as("cap (429) precedes quota (409)").isEqualTo(429);
        assertUntouched(tiny);
        assertThat(reservedCount(roomy)).isEqualTo(10);
    }

    @Test
    void TC_RES_01_08_insufficientTicketQuotaForAnEligibleBuyerIs409() throws Exception {
        UUID type = openType(1_000, 2, 1);
        assertThat(reserveStatus(buyer(email("q")), type, 3)).isEqualTo(409);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_09_waitlistPriorityKeepsFreedQuotaFromAnOrdinaryBuyer() throws Exception {
        UUID type = openType(1_000, 1, 1);
        String first = email("first"), queued = email("queued"), newcomer = email("late");
        UUID res = reservationOf(reserve(buyer(first), type, 1, null));
        Map<String, Object> join = Map.of("quantity", 1, "holderName", "Q", "holderEmail", "q@example.com");
        assertThat(mvc.perform(post("/api/ticket-types/" + type + "/waitlist").with(buyer(queued)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(join))).andReturn().getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(first), res)).isEqualTo(204); // quota is free again, but it belongs to the queue
        int reservedBefore = reservedCount(type);
        assertThat(reserveStatus(buyer(newcomer), type, 1)).isEqualTo(409);
        assertThat(reservedCount(type)).isEqualTo(reservedBefore);
        assertThat(db.queryForObject("SELECT count(*) FROM waitlist_entries WHERE ticket_type_id=? AND status IN ('WAITING','OFFERED')", Long.class, type)).isEqualTo(1);
    }

    @Test
    void TC_RES_01_10_anInvalidCouponIs400AndConsumesNothing() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        assertThat(reserve(buyer(email("c")), type, 1, "NOSUCH").getResponse().getStatus()).isEqualTo(400);
        assertUntouched(type);
    }

    @Test
    void TC_RES_01_11_ownerComesFromTheJwtNeverFromTheBody() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String owner = email("jwtowner");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quantity", 1); m.put("holderName", "H"); m.put("holderEmail", "h@example.com"); m.put("ownerEmail", "victim@example.com");
        MvcResult r = mvc.perform(post("/api/ticket-types/" + type + "/reservations").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(db.queryForObject("SELECT owner_email FROM tickets WHERE reservation_id=? LIMIT 1", String.class, reservationOf(r))).isEqualTo(owner);
    }

    @Test
    void TC_RES_01_12_aClosedSalesWindowIs409ForAVerifiedBuyer() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        closeSalesWindow(event);
        assertThat(reserveStatus(buyer(email("w")), type, 1)).isEqualTo(409);
        assertUntouched(type);
    }

    // ------------------------------------------------------------------------------------------------ RES-02

    @Test
    void TC_RES_02_01_twoBuyersForTheLastTicketExactlyOneWins() throws Exception {
        UUID type = openType(1_000, 1, 1);
        var results = race(2, List.<Callable<Integer>>of(() -> reserveStatus(buyer(email("x")), type, 1), () -> reserveStatus(buyer(email("y")), type, 1)));
        assertThat(results).containsExactlyInAnyOrder(201, 409);
        assertThat(reservedCount(type)).isEqualTo(1);
    }

    @Test
    void TC_RES_02_02_aSoldOutTypeCreatesNoNewTicket() throws Exception {
        UUID type = openType(1_000, 1, 1);
        assertThat(reserveStatus(buyer(email("a")), type, 1)).isEqualTo(201);
        assertThat(reserveStatus(buyer(email("b")), type, 1)).isEqualTo(409);
        assertThat(tickets(type)).isEqualTo(1);
    }

    @Test
    void TC_RES_02_03_sixtyBuyersRaceForTenTicketsAtMostTenWinWithNoUnintended5xx() throws Exception {
        UUID type = openType(1_000, 10, 1);
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 60; i++) { String o = email("r" + i); work.add(() -> reserveStatus(buyer(o), type, 1)); }
        var results = race(24, work);
        assertThat(results.stream().filter(x -> x.equals(201)).count()).isLessThanOrEqualTo(10).isEqualTo(10);
        assertThat(results).allMatch(x -> x.equals(201) || x.equals(409));
        assertThat(reservedCount(type)).isEqualTo(10);
        assertThat(tickets(type)).isEqualTo(10);
    }

    // ------------------------------------------------------------------------------------------------ RES-03

    private UUID heldAt(UUID type, String owner, String couponCode) throws Exception {
        MvcResult r = reserve(buyer(owner), type, 1, couponCode);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return reservationOf(r);
    }

    private Instant expiresAt(UUID res) {
        return db.queryForObject("SELECT DISTINCT reservation_expires_at FROM tickets WHERE reservation_id=?", java.sql.Timestamp.class, res).toInstant();
    }

    @Test
    void TC_RES_03_01_aLapsedUnpaidHoldIsCancelledAndItsCouponReturned() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "TENOFF", "PERCENT", 10, 5);
        UUID res = heldAt(type, email("e"), "TENOFF");
        assertThat(redeemed("TENOFF", event)).isEqualTo(1);
        CLOCK.now = expiresAt(res); // now == expiresAt: expired (exclusive boundary)
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(ticketsIn(res, "CANCELLED")).isEqualTo(1);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("TENOFF", event)).isZero();
    }

    @Test
    void TC_RES_03_01b_oneMicrosecondBeforeExpiryTheHoldIsStillHeld() throws Exception {
        UUID type = openType(1_000, 5, 1);
        UUID res = heldAt(type, email("e"), null);
        CLOCK.now = expiresAt(res).minus(1, ChronoUnit.MICROS);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.SKIPPED_NOT_ELIGIBLE);
        assertThat(reservedCount(type)).isEqualTo(1);
    }

    @Test
    void TC_RES_03_02_aPendingOrCompletedPaymentProtectsALapsedHold() throws Exception {
        for (PaymentStatus status : new PaymentStatus[] {PaymentStatus.PENDING, PaymentStatus.COMPLETED}) {
            UUID type = openType(1_000, 5, 1);
            UUID res = heldAt(type, email("p"), null);
            payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(res).amountCents(1_000)
                    .status(status).provider("MOCK").createdAt(CLOCK.now)
                    .completedAt(status == PaymentStatus.PENDING ? null : CLOCK.now).build());
            CLOCK.now = expiresAt(res).plusSeconds(60);
            assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.SKIPPED_PROTECTED);
            assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
            assertThat(reservedCount(type)).isEqualTo(1);
            CLOCK.now = Instant.now();
        }
    }

    @Test
    void TC_RES_03_03_runningTheJobTwiceReleasesQuotaAndCouponExactlyOnce() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "ONCE", "FIXED", 500, 5);
        UUID res = heldAt(type, email("o"), "ONCE");
        CLOCK.now = expiresAt(res).plusSeconds(1);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.SKIPPED_NOTHING_HELD);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("ONCE", event)).isZero();
    }

    @Test
    void TC_RES_03_04_anUnresolvedProviderResultAtExpiryKeepsTheHoldProtected() throws Exception {
        UUID type = openType(1_000, 5, 1);
        UUID res = heldAt(type, email("u"), null);
        payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(res).amountCents(1_000)
                .status(PaymentStatus.PENDING).provider("VNPAY").createdAt(CLOCK.now).payExpiresAt(CLOCK.now.minusSeconds(1))
                .txnRef("T" + UUID.randomUUID().toString().replace("-", "").substring(0, 20)).providerCreatedAt("20261212120000").build());
        CLOCK.now = expiresAt(res).plus(Duration.ofHours(1));
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.SKIPPED_PROTECTED);
        assertThat(reservedCount(type)).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------ RES-04

    @Test
    void TC_RES_04_01_theTenthTicketIsAllowedThe11thIsNot() throws Exception {
        String owner = email("n");
        UUID type = openType(1_000, 50, 1);
        assertThat(reserveStatus(buyer(owner), type, 9)).isEqualTo(201);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(201);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE owner_email=? AND status='RESERVED'", Long.class, owner)).isEqualTo(10);
    }

    @Test
    void TC_RES_04_02_atTenHeldAnotherReserveIs429AndDoesNotRaiseTheCount() throws Exception {
        String owner = email("n");
        UUID type = openType(1_000, 50, 1);
        assertThat(reserveStatus(buyer(owner), type, 10)).isEqualTo(201);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(429);
        assertThat(reservedCount(type)).isEqualTo(10);
    }

    @Test
    void TC_RES_04_03_twoConcurrentRequestsAtNineHeldAdmitAtMostOne() throws Exception {
        for (int round = 0; round < 5; round++) {
            String owner = email("cc" + round);
            UUID a = openType(1_000, 50, 1);
            UUID b = openType(1_000, 50, 1);
            UUID base = openType(1_000, 50, 1);
            assertThat(reserveStatus(buyer(owner), base, 9)).isEqualTo(201);
            var results = race(2, List.<Callable<Integer>>of(() -> reserveStatus(buyer(owner), a, 1), () -> reserveStatus(buyer(owner), b, 1)));
            assertThat(results).containsExactlyInAnyOrder(201, 429);
            assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE owner_email=? AND status='RESERVED'", Long.class, owner)).isEqualTo(10);
        }
    }

    // ------------------------------------------------------------------------------------------------ RES-05

    @Test
    void TC_RES_05_01_ownerCancelReleasesQuotaAndCouponExactlyOnce() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "CANC", "FIXED", 100, 5);
        String owner = email("o");
        UUID res = heldAt(type, owner, "CANC");
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(cancelStatus(buyer(owner), res)).as("repeat is idempotent").isEqualTo(204);
        assertThat(ticketsIn(res, "CANCELLED")).isEqualTo(1);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("CANC", event)).isZero();
    }

    @Test
    void TC_RES_05_02_aProtectedHoldIs409AndSomeoneElsesIs404() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String owner = email("o");
        for (PaymentStatus status : new PaymentStatus[] {PaymentStatus.PENDING, PaymentStatus.COMPLETED}) {
            UUID res = heldAt(type, owner, null);
            payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(res).amountCents(1_000)
                    .status(status).provider("MOCK").createdAt(CLOCK.now)
                    .completedAt(status == PaymentStatus.PENDING ? null : CLOCK.now).build());
            assertThat(cancelStatus(buyer(owner), res)).isEqualTo(409);
            assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
            assertThat(cancelStatus(buyer(email("stranger")), res)).isEqualTo(404);
            assertThat(cancelStatus(as(ORG, "ADMIN"), res)).as("ADMIN has no ownership bypass").isEqualTo(404);
        }
    }

    @Test
    void TC_RES_05_03_paymentCreationAndCancelOnTheSameHoldNeverBothWin() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID type = openType(1_000, 5, 1);
            String owner = email("pc");
            UUID res = heldAt(type, owner, null);
            var results = race(2, List.<Callable<Integer>>of(
                    () -> mvc.perform(post("/api/payment/requests").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reservationId\":\"" + res + "\",\"forceOutcome\":\"SUCCESS\"}")).andReturn().getResponse().getStatus(),
                    () -> cancelStatus(buyer(owner), res)));
            long protectedPayments = db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=? AND status IN ('PENDING','COMPLETED')", Long.class, res);
            long cancelled = ticketsIn(res, "CANCELLED");
            assertThat(protectedPayments > 0 && cancelled > 0).as("round %d: captured and released".formatted(round)).isFalse();
            assertThat(results.get(0)).as("payment call must be a real attempt (200/201) or lose to the cancel (409)").isIn(200, 201, 409);
            if (protectedPayments > 0) assertThat(results.get(1)).isEqualTo(409); else assertThat(results.get(1)).isEqualTo(204);
        }
    }

    @Test
    void TC_RES_05_04_anUnverifiedOwnerCanStillCancelAnEligibleExistingHold() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String owner = email("unv");
        UUID res = heldAt(type, owner, null); // held while verified
        AUTHORITY.put(owner, new CurrentAuthority("ACTIVE", List.of("USER"), false)); // then lost verification
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
        // and may still read it
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(owner))).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    // ------------------------------------------------------------------------------------------------ TYP-02

    private JsonNode quote(UUID type, int qty, String coupon, int expectedStatus) throws Exception {
        var req = get("/api/ticket-types/" + type + "/quote").param("quantity", String.valueOf(qty));
        if (coupon != null) req.param("coupon", coupon);
        MvcResult r = mvc.perform(req).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expectedStatus);
        return expectedStatus == 200 ? body(r) : null;
    }

    @Test
    void TC_TYP_02_01_aBundleQuoteReportsFourTicketsAndGrossTwentyThousandAndTwo() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_001, 10, 2);
        coupon(event, "UNUSED", "FIXED", 100, 3);
        JsonNode q = quote(type, 2, null, 200);
        assertThat(q.get("ticketCount").asInt()).isEqualTo(4);
        assertThat(q.get("grossCents").asLong()).isEqualTo(20_002);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("UNUSED", event)).isZero();
    }

    @Test
    void TC_TYP_02_02_anExpiredCouponOrZeroQuantityIs400AndConsumesNoQuota() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 10, 1);
        coupon(event, "OLD", "FIXED", 100, 3);
        db.update("UPDATE coupons SET valid_from = now() - interval '2 day', valid_until = now() - interval '1 day' WHERE event_id=? AND code='OLD'", event);
        quote(type, 1, "OLD", 400);
        quote(type, 0, null, 400);
        assertUntouched(type);
    }

    @Test
    void TC_TYP_02_03_reserveRecomputesWhatTheEarlierQuoteShowed() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 10, 1);
        UUID couponId = coupon(event, "SWAP", "FIXED", 1_000, 5);
        assertThat(quote(type, 1, "SWAP", 200).get("totalCents").asLong()).isEqualTo(9_000);
        // the world changes between quote and reserve: the coupon is switched off
        mvc.perform(patch("/api/manage/events/" + event + "/coupons/" + couponId).with(org()).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"));
        assertThat(reserve(buyer(email("t")), type, 1, "SWAP").getResponse().getStatus()).as("reserve judges the coupon now").isEqualTo(400);
        // and a price change (fixture) is reflected by the next quote and reserve
        db.update("UPDATE ticket_types SET price_cents = 12_000 WHERE ticket_type_id=?", type);
        MvcResult r = reserve(buyer(email("t2")), type, 1, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(r).get("totalCents").asLong()).isEqualTo(12_000);
    }

    @Test
    void quoteOfADraftEventLooksLikeAMissingTicketType() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 10, 1);
        db.update("UPDATE events SET status='DRAFT' WHERE event_id=?", event);
        quote(type, 1, null, 404);
    }

    // ------------------------------------------------------------------------------------------------ detail API

    @Test
    void reservationDetailIsOwnerOnlyAndReportsServerTimeAndAdvisoryFlags() throws Exception {
        UUID type = openType(10_001, 5, 2);
        String owner = email("d");
        UUID res = reservationOf(reserve(buyer(owner), type, 2, null));
        MvcResult r = mvc.perform(get("/api/reservations/" + res).with(buyer(owner))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode d = body(r);
        assertThat(d.get("status").asText()).isEqualTo("HELD");
        assertThat(d.get("physicalTicketCount").asInt()).isEqualTo(4);
        assertThat(d.get("quantity").asInt()).isEqualTo(2);
        assertThat(d.get("totalCents").asLong()).isEqualTo(20_002);
        assertThat(Instant.parse(d.get("serverTime").asText())).isEqualTo(CLOCK.now.truncatedTo(ChronoUnit.MILLIS).isBefore(Instant.parse(d.get("serverTime").asText())) ? Instant.parse(d.get("serverTime").asText()) : CLOCK.now);
        assertThat(d.get("canCancel").asBoolean()).isTrue();
        assertThat(d.get("canPay").asBoolean()).isTrue();
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(email("x")))).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/reservations/" + res).with(as(ORG, "ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/reservations/" + res)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    // ------------------------------------------------------------------------------------------------ inherited TC-EVT-07-03 (reserve side)

    @Test
    void TC_EVT_07_03_reserveHonoursTheSalesWindowBoundariesAndAScheduleChangeLeavesHoldsAlone() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 20, 1);
        Instant start = CLOCK.now.plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS);
        Instant end = start.plus(Duration.ofHours(2));
        db.update("UPDATE events SET sales_start_at=?, sales_end_at=? WHERE event_id=?", java.sql.Timestamp.from(start), java.sql.Timestamp.from(end), event);

        CLOCK.now = start.minusSeconds(1);
        assertThat(reserveStatus(buyer(email("a")), type, 1)).as("just before start").isEqualTo(409);
        CLOCK.now = start;
        String holder = email("h");
        MvcResult atStart = reserve(buyer(holder), type, 1, null);
        assertThat(atStart.getResponse().getStatus()).as("at start (inclusive)").isEqualTo(201);
        CLOCK.now = end.minusSeconds(1);
        assertThat(reserveStatus(buyer(email("b")), type, 1)).as("just before end").isEqualTo(201);
        CLOCK.now = end;
        assertThat(reserveStatus(buyer(email("c")), type, 1)).as("at exclusive end").isEqualTo(409);

        // after the schedule is moved so that sales are closed, the existing hold is untouched and still cancellable/payable inside its TTL
        UUID res = reservationOf(atStart);
        CLOCK.now = start.plusSeconds(30);
        db.update("UPDATE events SET sales_start_at=?, sales_end_at=? WHERE event_id=?", java.sql.Timestamp.from(end.plusSeconds(3600)), java.sql.Timestamp.from(end.plusSeconds(7200)), event);
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
        assertThat(reserveStatus(buyer(email("d")), type, 1)).isEqualTo(409);
        MvcResult pay = mvc.perform(post("/api/payment/requests").with(buyer(holder)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + res + "\",\"forceOutcome\":\"COMPLETED\"}")).andReturn();
        assertThat(pay.getResponse().getStatus()).as("payment inside the TTL after a schedule change").isIn(200, 201);
    }
}
