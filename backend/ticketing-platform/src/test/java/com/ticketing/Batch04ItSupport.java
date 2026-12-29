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
 * Shared scaffolding of the BATCH-04 QA matrix suites: real Spring Security chain + controllers + services over a
 * Flyway-migrated PostgreSQL 16 Testcontainer, a controllable clock, and Identity's authority lookup replaced. The
 * per-IP rate limit is raised here (its own HTTP coverage is {@code Batch04RateLimitIT}). Test method names start with
 * the QA test-case id (R01_02 = R01-02) so execution results are mapped mechanically from the surefire report.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, Batch04ItSupport.ClockConfigForTest.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.rate-limit.reservations-per-window=100000",
        "ticketing.rate-limit.waitlist-per-window=100000",
        "ticketing.rate-limit.payments-per-window=100000",
        "ticketing.reservation.max-active-per-email=10",
        "ticketing.require-verified-email=true",
        "ticketing.payment.allow-force-outcome=true",
        "ticketing.payment.provider=mock"
})
abstract class Batch04ItSupport {

    static final String ORG = "organizer.qa@example.com";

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

    /** Per-account authority overrides (default: ACTIVE and verified). Non-ACTIVE accounts are refused with 403 like Identity-backed lookup. */
    static final Map<String, CurrentAuthority> AUTHORITY = new ConcurrentHashMap<>();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ReservationExpiryService expiry;
    @Autowired PaymentRequestRepositoryPort payments;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void resetClockAndAuthority() {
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
    void unverified(String owner) { AUTHORITY.put(owner, new CurrentAuthority("ACTIVE", List.of("USER"), false)); }

    JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }

    UUID publishedEvent() throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", "QA " + UUID.randomUUID());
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

    MvcResult reserveRaw(RequestPostProcessor who, UUID typeId, Map<String, Object> m) throws Exception {
        var req = post("/api/ticket-types/" + typeId + "/reservations").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m));
        if (who != null) req.with(who);
        return mvc.perform(req).andReturn();
    }

    MvcResult reserve(RequestPostProcessor who, UUID typeId, int qty, String coupon) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quantity", qty); m.put("holderName", "Holder"); m.put("holderEmail", "holder@example.com");
        if (coupon != null) m.put("couponCode", coupon);
        return reserveRaw(who, typeId, m);
    }

    int reserveStatus(RequestPostProcessor who, UUID typeId, int qty) throws Exception { return reserve(who, typeId, qty, null).getResponse().getStatus(); }
    UUID reservationOf(MvcResult created) throws Exception { return UUID.fromString(body(created).get("reservationId").asText()); }

    UUID hold(String owner, UUID type, int qty) throws Exception {
        MvcResult r = reserve(buyer(owner), type, qty, null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return reservationOf(r);
    }

    int cancelStatus(RequestPostProcessor who, UUID reservationId) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/cancel").with(who)).andReturn().getResponse().getStatus();
    }

    JsonNode detail(String owner, UUID reservationId) throws Exception {
        MvcResult r = mvc.perform(get("/api/reservations/" + reservationId).with(buyer(owner))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r);
    }

    UUID coupon(UUID eventId, String code, String type, long value, Integer max, UUID ticketTypeId) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("type", type); m.put("value", value);
        if (max != null) m.put("maxRedemptions", max);
        if (ticketTypeId != null) m.put("ticketTypeId", ticketTypeId);
        MvcResult r = mvc.perform(post("/api/manage/events/" + eventId + "/coupons").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("couponId").asText());
    }
    UUID coupon(UUID eventId, String code, String type, long value, Integer max) throws Exception { return coupon(eventId, code, type, value, max, null); }

    void deactivate(UUID eventId, UUID couponId) throws Exception {
        mvc.perform(patch("/api/manage/events/" + eventId + "/coupons/" + couponId).with(org()).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"));
    }

    MvcResult joinWaitlist(String owner, UUID type, int qty) throws Exception {
        Map<String, Object> join = Map.of("quantity", qty, "holderName", "Q", "holderEmail", "q@example.com");
        return mvc.perform(post("/api/ticket-types/" + type + "/waitlist").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(join))).andReturn();
    }

    void payment(UUID reservation, PaymentStatus status) {
        payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(reservation).amountCents(1_000)
                .status(status).provider("MOCK").createdAt(CLOCK.now)
                // V17: a settled payment always carries completed_at (chk_pr_completed_at)
                .completedAt(status == PaymentStatus.PENDING ? null : CLOCK.now).build());
    }

    UUID eventOf(UUID typeId) { return db.queryForObject("SELECT event_id FROM ticket_types WHERE ticket_type_id=?", UUID.class, typeId); }
    int reservedCount(UUID typeId) { return db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, typeId); }
    int issuedCount(UUID typeId) { return db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, typeId); }
    long tickets(UUID typeId) { return db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=?", Long.class, typeId); }
    long ticketsIn(UUID reservationId, String status) { return db.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND status=?", Long.class, reservationId, status); }
    long heldBy(String owner) { return db.queryForObject("SELECT count(*) FROM tickets WHERE lower(owner_email)=lower(?) AND status='RESERVED'", Long.class, owner); }
    int redeemed(String code, UUID eventId) { return db.queryForObject("SELECT redeemed_count FROM coupons WHERE event_id=? AND code=?", Integer.class, eventId, code); }
    long outboxRows() { return db.queryForObject("SELECT count(*) FROM outbox_events", Long.class); }
    Instant expiresAt(UUID res) { return db.queryForObject("SELECT DISTINCT reservation_expires_at FROM tickets WHERE reservation_id=?", java.sql.Timestamp.class, res).toInstant(); }

    void assertUntouched(UUID typeId) {
        assertThat(tickets(typeId)).as("no ticket created").isZero();
        assertThat(reservedCount(typeId)).as("reserved_count unchanged").isZero();
    }

    void setSalesWindow(UUID eventId, Instant start, Instant end) {
        db.update("UPDATE events SET sales_start_at=?, sales_end_at=? WHERE event_id=?", java.sql.Timestamp.from(start), java.sql.Timestamp.from(end), eventId);
    }
    void closeSalesWindow(UUID eventId) { setSalesWindow(eventId, Instant.now().plus(Duration.ofDays(1)), Instant.now().plus(Duration.ofDays(5))); }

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

    static long count(List<Object> results, Object value) { return results.stream().filter(value::equals).count(); }
}
