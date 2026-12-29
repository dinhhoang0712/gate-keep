package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Canonical BATCH-03 event / ticket-type API coverage over the real Spring Security chain, controllers, services and
 * Flyway-migrated PostgreSQL 16 (Testcontainers). No repository, clock-sensitive rule or database constraint is mocked;
 * only Identity's authority lookup is replaced (Identity is not part of this test) and the clock is made controllable
 * so the T0 / T0+1 microsecond boundaries are exact. Each test method name starts with the canonical test-case id
 * (TC_EVT_01_01 = TC-EVT-01-01) so the executed result maps one-to-one to docs/qa/batch-03/test-cases.csv.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CanonicalEventApiIT.ClockConfigForTest.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false"
})
class CanonicalEventApiIT {

    static final String A = "owner.a@example.com";
    static final String B = "owner.b@example.com";
    static final String ADM = "admin@example.com";
    static final String USR = "buyer@example.com";

    /** Controllable clock: services read it; Bean Validation's {@code @Future} deliberately uses the real time. */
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

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void setUp() {
        CLOCK.now = Instant.now();
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> {
            Jwt jwt = i.getArgument(0);
            return new CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    // ------------------------------------------------------------------------------------------------ helpers

    static RequestPostProcessor as(String email, String role) {
        return jwt().jwt(j -> j.subject(email).claim("email", email).claim("roles", List.of(role)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    static RequestPostProcessor orgA() { return as(A, "ORGANIZER"); }
    static RequestPostProcessor orgB() { return as(B, "ORGANIZER"); }
    static RequestPostProcessor admin() { return as(ADM, "ADMIN"); }
    static RequestPostProcessor user() { return as(USR, "USER"); }

    static Instant inDays(long d) { return Instant.now().plus(Duration.ofDays(d)).truncatedTo(ChronoUnit.SECONDS); }

    static String tag() { return "CAN" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    Map<String, Object> eventBody(String name, Instant start, Instant end) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("venue", "Hall " + name);
        m.put("startsAt", start.toString());
        m.put("endsAt", end.toString());
        m.put("description", "desc");
        return m;
    }

    MvcResult postEvent(RequestPostProcessor who, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/event").with(who).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andReturn();
    }

    JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }

    UUID createEvent(RequestPostProcessor who, String name, String status, long startDays) throws Exception {
        Map<String, Object> b = eventBody(name, inDays(startDays), inDays(startDays).plusSeconds(7200));
        if (status != null) b.put("status", status);
        MvcResult r = postEvent(who, b);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(body(r).get("eventId").asText());
    }

    int patchStatus(UUID id, RequestPostProcessor who, Map<String, Object> body) throws Exception {
        return patchRes(id, who, body).getResponse().getStatus();
    }

    MvcResult patchRes(UUID id, RequestPostProcessor who, Map<String, Object> body) throws Exception {
        return mvc.perform(patch("/api/event/" + id).with(who).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andReturn();
    }

    /** Builds a GET from a URL whose query string is form-encoded (like a browser) without double encoding it. */
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req(String url, RequestPostProcessor... who) {
        int q = url.indexOf('?');
        var r = get(q < 0 ? url : url.substring(0, q));
        if (q >= 0) {
            for (String pair : url.substring(q + 1).split("&")) {
                int eq = pair.indexOf('=');
                String k = java.net.URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), java.nio.charset.StandardCharsets.UTF_8);
                String v = eq < 0 ? "" : java.net.URLDecoder.decode(pair.substring(eq + 1), java.nio.charset.StandardCharsets.UTF_8);
                r.param(k, v);
            }
        }
        for (var w : who) r.with(w);
        return r;
    }

    int getStatus(String url, RequestPostProcessor... who) throws Exception {
        return mvc.perform(req(url, who)).andReturn().getResponse().getStatus();
    }

    JsonNode getJson(String url, RequestPostProcessor... who) throws Exception {
        var res = mvc.perform(req(url, who)).andReturn();
        assertThat(res.getResponse().getStatus()).as(url + " " + res.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(res.getResponse().getContentAsString());
    }

    Map<String, Object> row(UUID id) {
        return db.queryForMap("SELECT * FROM events WHERE event_id = ?", id);
    }

    String statusOf(UUID id) { return (String) row(id).get("status"); }

    long eventsNamed(String prefix) {
        return db.queryForObject("SELECT count(*) FROM events WHERE name LIKE ?", Long.class, prefix + "%");
    }

    static Timestamp ts(Instant i) { return Timestamp.from(i); }

    UUID insertEvent(String name, String status, String organizer, Instant start, Instant end) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO events(event_id, name, venue, starts_at, ends_at, status, organizer_id, category) VALUES (?,?,?,?,?,?,?, 'OTHER')",
                id, name, "Venue", ts(start), ts(end), status, organizer);
        return id;
    }

    UUID insertType(UUID eventId, int quota) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO ticket_types(ticket_type_id, event_id, name, price_cents, quota, valid_from, valid_until) VALUES (?,?,?,?,?,?,?)",
                id, eventId, "T", 1000, quota, ts(Instant.now()), ts(Instant.now().plus(Duration.ofDays(30))));
        return id;
    }

    UUID insertTicket(UUID eventId, UUID typeId, String status, UUID reservationId) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO tickets(ticket_id, ticket_type_id, event_id, status, reservation_id, valid_from, valid_until, owner_email, price_cents) VALUES (?,?,?,?,?,?,?,?,1000)",
                id, typeId, eventId, status, reservationId, ts(Instant.now()), ts(Instant.now().plus(Duration.ofDays(30))), USR);
        return id;
    }

    Map<String, Object> typeBody(String name, Object price, int quota) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        if (price != null) m.put("priceCents", price);
        m.put("quota", quota);
        m.put("validFrom", Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS).toString());
        m.put("validUntil", Instant.now().plus(Duration.ofDays(20)).truncatedTo(ChronoUnit.SECONDS).toString());
        return m;
    }

    MvcResult postType(UUID eventId, RequestPostProcessor who, Map<String, Object> body) throws Exception {
        var req = post("/api/event/" + eventId + "/ticket-types").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
        if (who != null) req.with(who);
        return mvc.perform(req).andReturn();
    }

    long typesOf(UUID eventId) {
        return db.queryForObject("SELECT count(*) FROM ticket_types WHERE event_id = ?", Long.class, eventId);
    }

    static String emoji(int n) { return "😀".repeat(n); }

    // ------------------------------------------------------------------------------------------------ EVT-01 create

    @Test
    void TC_EVT_01_01_createDraftIsOwnedByCallerAndHiddenFromAnonymous() throws Exception {
        String name = tag();
        Map<String, Object> b = eventBody(name, inDays(5), inDays(5).plusSeconds(3600));
        b.put("status", "DRAFT");
        MvcResult r = postEvent(orgA(), b);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        JsonNode n = body(r);
        assertThat(n.get("status").asText()).isEqualTo("DRAFT");
        assertThat(r.getResponse().getContentAsString()).doesNotContain(A).doesNotContain("organizer").doesNotContain("cancelledBy");
        UUID id = UUID.fromString(n.get("eventId").asText());
        assertThat(row(id).get("organizer_id")).isEqualTo(A);
        assertThat(statusOf(id)).isEqualTo("DRAFT");
        assertThat(getJson("/api/event?q=" + name).size()).isZero();
        assertThat(getJson("/api/event?q=" + name + "&page=0&size=5").get("totalElements").asLong()).isZero();
    }

    @Test
    void TC_EVT_01_02_invalidDatesAreRejectedWithoutWriting() throws Exception {
        String name = tag();
        Instant future = inDays(5);
        assertThat(postEvent(orgA(), eventBody(name + "a", Instant.now().minusSeconds(3600), Instant.now().plusSeconds(60))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postEvent(orgA(), eventBody(name + "b", future, future)).getResponse().getStatus()).isEqualTo(400);
        MvcResult r = postEvent(orgA(), eventBody(name + "c", future, future.minusSeconds(10)));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).has("message")).isTrue();
        assertThat(body(r).get("status").asInt()).isEqualTo(400);
        assertThat(eventsNamed(name)).isZero();
    }

    @Test
    void TC_EVT_01_03_roleAndOwnerComeFromTheTokenNotTheBody() throws Exception {
        String name = tag();
        Map<String, Object> b = eventBody(name + "u", inDays(5), inDays(5).plusSeconds(3600));
        b.put("ownerEmail", A);
        b.put("roles", List.of("ADMIN"));
        assertThat(postEvent(user(), b).getResponse().getStatus()).isEqualTo(403);
        assertThat(eventsNamed(name)).isZero();
        Map<String, Object> c = eventBody(name + "b", inDays(5), inDays(5).plusSeconds(3600));
        c.put("ownerEmail", A);
        c.put("organizerId", A);
        MvcResult r = postEvent(orgB(), c);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(row(UUID.fromString(body(r).get("eventId").asText())).get("organizer_id")).isEqualTo(B);
    }

    @Test
    void TC_EVT_01_S1_statusDefaultsToPublishedAndCategoryToOther() throws Exception {
        MvcResult r = postEvent(orgA(), eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600)));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        UUID id = UUID.fromString(body(r).get("eventId").asText());
        assertThat(body(r).get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(body(r).get("category").asText()).isEqualTo("OTHER");
        assertThat(row(id).get("category")).isEqualTo("OTHER");
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
    }

    @Test
    void TC_EVT_01_S2_lengthLimitsCountUnicodeCodePoints() throws Exception {
        String t = tag();
        Map<String, Object> ok = eventBody(emoji(160), inDays(5), inDays(5).plusSeconds(3600));
        ok.put("venue", emoji(200));
        ok.put("description", emoji(4000));
        MvcResult r = postEvent(orgA(), ok);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(body(r).get("name").asText().codePointCount(0, body(r).get("name").asText().length())).isEqualTo(160);
        long before = db.queryForObject("SELECT count(*) FROM events", Long.class);
        for (String field : List.of("name", "venue", "description")) {
            Map<String, Object> bad = eventBody(t, inDays(5), inDays(5).plusSeconds(3600));
            bad.put(field, emoji(field.equals("name") ? 161 : field.equals("venue") ? 201 : 4001));
            assertThat(postEvent(orgA(), bad).getResponse().getStatus()).as(field).isEqualTo(400);
        }
        assertThat(db.queryForObject("SELECT count(*) FROM events", Long.class)).isEqualTo(before);
    }

    @Test
    void TC_EVT_01_S3_statusAndJsonErrorsAreUniform400() throws Exception {
        long before = db.queryForObject("SELECT count(*) FROM events", Long.class);
        for (String status : List.of("CANCELLED", "COMPLETED")) {
            Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
            b.put("status", status);
            assertThat(postEvent(orgA(), b).getResponse().getStatus()).as(status).isEqualTo(400);
        }
        Map<String, Object> x = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
        x.put("status", "X");
        assertThat(postEvent(orgA(), x).getResponse().getStatus()).isEqualTo(400);
        int broken = mvc.perform(post("/api/event").with(orgA()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":"))
                .andReturn().getResponse().getStatus();
        assertThat(broken).isEqualTo(400);
        assertThat(db.queryForObject("SELECT count(*) FROM events", Long.class)).isEqualTo(before);
    }

    @Test
    void TC_EVT_01_S4_anonymousCreateIs401() throws Exception {
        String name = tag();
        int status = mvc.perform(post("/api/event").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(eventBody(name, inDays(5), inDays(5).plusSeconds(3600))))).andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(401);
        assertThat(eventsNamed(name)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ EVT-02 publish

    @Test
    void TC_EVT_02_01_publishDraftMakesItPublic() throws Exception {
        String name = tag();
        UUID id = createEvent(orgA(), name, "DRAFT", 5);
        assertThat(getStatus("/api/event/" + id)).isEqualTo(404);
        assertThat(patchStatus(id, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        assertThat(getJson("/api/event?q=" + name).size()).isEqualTo(1);
        assertThat(getJson("/api/event/" + id).get("status").asText()).isEqualTo("PUBLISHED");
    }

    @Test
    void TC_EVT_02_02_anotherOrganizerCannotPublish() throws Exception {
        UUID id = createEvent(orgA(), tag(), "DRAFT", 5);
        assertThat(patchStatus(id, orgB(), Map.of("status", "PUBLISHED"))).isEqualTo(404);
        assertThat(statusOf(id)).isEqualTo("DRAFT");
    }

    @Test
    void TC_EVT_02_03_cancelledAndCompletedCannotBePublished() throws Exception {
        UUID cancelled = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"))).isEqualTo(200);
        UUID completed = insertEvent(tag(), "COMPLETED", A, inDays(5), inDays(5).plusSeconds(3600));
        assertThat(patchStatus(cancelled, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(patchStatus(completed, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(statusOf(cancelled)).isEqualTo("CANCELLED");
        assertThat(statusOf(completed)).isEqualTo("COMPLETED");
    }

    @Test
    void TC_EVT_02_S1_expiredDraftCannotBePublishedAtTheBoundary() throws Exception {
        Instant t0 = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MICROS);
        UUID atT0 = insertEvent(tag(), "DRAFT", A, t0.minus(Duration.ofHours(2)), t0);
        UUID before = insertEvent(tag(), "DRAFT", A, t0.minus(Duration.ofHours(2)), t0.minus(1, ChronoUnit.MICROS));
        CLOCK.now = t0;
        assertThat(patchStatus(atT0, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(patchStatus(before, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(statusOf(atT0)).isEqualTo("DRAFT");
        assertThat(statusOf(before)).isEqualTo("DRAFT");
    }

    @Test
    void TC_EVT_02_S2_publishIsIdempotentAdminMayPublishAndNoTypesIsAllowed() throws Exception {
        UUID published = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(published, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(200);
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 5);
        assertThat(patchStatus(draft, admin(), Map.of("status", "PUBLISHED"))).isEqualTo(200);
        assertThat(statusOf(draft)).isEqualTo("PUBLISHED");
        assertThat(getJson("/api/event/" + draft + "/ticket-types").size()).isZero();
        assertThat(typesOf(draft)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, draft)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ EVT-03 cancel

    @Test
    void TC_EVT_03_01_cancelRecordsMetadataAndHidesTheEvent() throws Exception {
        Instant t0 = Instant.now().truncatedTo(ChronoUnit.MICROS);
        CLOCK.now = t0;
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 5);
        UUID pub = createEvent(orgA(), tag(), "PUBLISHED", 5);
        for (UUID id : List.of(draft, pub)) {
            assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "Weather"))).isEqualTo(200);
            Map<String, Object> r = row(id);
            assertThat(r.get("status")).isEqualTo("CANCELLED");
            assertThat(((java.sql.Timestamp) r.get("cancelled_at")).toInstant()).isEqualTo(t0);
            assertThat(r.get("cancel_reason")).isEqualTo("Weather");
            assertThat(r.get("cancelled_by")).isEqualTo(A);
            assertThat(getStatus("/api/event/" + id)).isEqualTo(404);
        }
    }

    @Test
    void TC_EVT_03_02_anotherOrganizerCannotCancel() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(id, orgB(), Map.of("status", "CANCELLED", "cancelReason", "x"))).isEqualTo(404);
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        assertThat(row(id).get("cancelled_at")).isNull();
    }

    @Test
    void TC_EVT_03_03_secondCancelKeepsOriginalMetadataAndPublishAfterIs409() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "first"))).isEqualTo(200);
        Map<String, Object> first = row(id);
        CLOCK.now = CLOCK.now.plusSeconds(60);
        assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "second"))).isEqualTo(200);
        Map<String, Object> second = row(id);
        assertThat(second.get("cancelled_at")).isEqualTo(first.get("cancelled_at"));
        assertThat(second.get("cancel_reason")).isEqualTo("first");
        assertThat(patchStatus(id, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
    }

    @Test
    void TC_EVT_03_S1_cancelLeavesTicketsPaymentsAndCountersUntouched() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        UUID type = insertType(id, 20);
        UUID reservation = UUID.randomUUID();
        insertTicket(id, type, "ISSUED", null);
        insertTicket(id, type, "RESERVED", reservation);
        db.update("UPDATE ticket_types SET issued_count = 1, reserved_count = 1 WHERE ticket_type_id = ?", type);
        db.update("INSERT INTO payment_requests(reservation_id, amount_cents, status, provider, provider_environment) VALUES (?, 1000, 'PENDING', 'MOCK', 'MOCK_SIMULATED')", reservation);
        String snapshot = "SELECT string_agg(t::text, '|' ORDER BY ticket_id) FROM tickets t WHERE event_id = ?";
        String tickets = db.queryForObject(snapshot, String.class, id);
        String payments = db.queryForObject("SELECT string_agg(p::text, '|') FROM payment_requests p WHERE reservation_id = ?", String.class, reservation);
        String counters = db.queryForObject("SELECT issued_count || '/' || reserved_count FROM ticket_types WHERE ticket_type_id = ?", String.class, type);
        assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"))).isEqualTo(200);
        assertThat(db.queryForObject(snapshot, String.class, id)).isEqualTo(tickets);
        assertThat(db.queryForObject("SELECT string_agg(p::text, '|') FROM payment_requests p WHERE reservation_id = ?", String.class, reservation)).isEqualTo(payments);
        assertThat(db.queryForObject("SELECT issued_count || '/' || reserved_count FROM ticket_types WHERE ticket_type_id = ?", String.class, type)).isEqualTo(counters);
        assertThat(db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id = ? AND status = 'REFUNDED'", Long.class, reservation)).isZero();
    }

    @Test
    void TC_EVT_03_S2_reasonIsRequiredAndLimitedTo500CodePoints() throws Exception {
        for (Object reason : new Object[]{null, "", "   ", emoji(501)}) {
            UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("status", "CANCELLED");
            if (reason != null) b.put("cancelReason", reason);
            assertThat(patchStatus(id, orgA(), b)).as(String.valueOf(reason == null ? "missing" : reason.toString().length())).isEqualTo(400);
            assertThat(statusOf(id)).isEqualTo("PUBLISHED");
            assertThat(row(id).get("cancelled_at")).isNull();
        }
        UUID ok = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(ok, orgA(), Map.of("status", "CANCELLED", "cancelReason", emoji(500)))).isEqualTo(200);
        assertThat(statusOf(ok)).isEqualTo("CANCELLED");
    }

    @Test
    void TC_EVT_03_S3_expiredEventsCannotBeCancelled() throws Exception {
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 2);
        UUID pub = createEvent(orgA(), tag(), "PUBLISHED", 2);
        CLOCK.now = inDays(2).plusSeconds(7201);
        assertThat(patchStatus(draft, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"))).isEqualTo(409);
        assertThat(patchStatus(pub, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"))).isEqualTo(409);
        assertThat(statusOf(draft)).isEqualTo("DRAFT");
        assertThat(statusOf(pub)).isEqualTo("PUBLISHED");
        // U-05: an expired draft can be neither edited, published nor given ticket types
        assertThat(patchStatus(draft, orgA(), Map.of("status", "PUBLISHED"))).isEqualTo(409);
        assertThat(patchStatus(draft, orgA(), Map.of("name", "renamed"))).isEqualTo(409);
        assertThat(postType(draft, orgA(), typeBody("T", 1000, 5)).getResponse().getStatus()).isEqualTo(409);
        assertThat(typesOf(draft)).isZero();
    }

    @Test
    void TC_EVT_03_S4_adminCancelIsAttributedButNotExposed() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        MvcResult r = patchRes(id, admin(), Map.of("status", "CANCELLED", "cancelReason", "policy"));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(row(id).get("cancelled_by")).isEqualTo(ADM);
        assertThat(r.getResponse().getContentAsString()).doesNotContain("cancelledBy").doesNotContain(ADM);
        assertThat(body(r).get("cancelReason").asText()).isEqualTo("policy");
    }

    @Test
    void TC_EVT_03_S5_retryAfterCancelRespectsOwnershipAndKeepsMetadata() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "keep"))).isEqualTo(200);
        Map<String, Object> before = row(id);
        assertThat(patchStatus(id, orgB(), Map.of("status", "CANCELLED", "cancelReason", "other"))).isEqualTo(404);
        assertThat(patchStatus(id, orgA(), Map.of("status", "CANCELLED"))).isEqualTo(400);
        Map<String, Object> after = row(id);
        assertThat(after.get("cancel_reason")).isEqualTo("keep");
        assertThat(after.get("cancelled_at")).isEqualTo(before.get("cancelled_at"));
        assertThat(after.get("cancelled_by")).isEqualTo(A);
    }

    // ------------------------------------------------------------------------------------------------ EVT-04 public catalog

    List<UUID> publishedBatch(String tag, int n, RequestPostProcessor who) throws Exception {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) ids.add(createEvent(who, tag + " show " + i, "PUBLISHED", 10 + i));
        return ids;
    }

    @Test
    void TC_EVT_04_01_pagingReturnsUniquePublishedEventsAndExactTotals() throws Exception {
        String t = tag();
        publishedBatch(t, 25, orgA());
        createEvent(orgA(), t + " draft", "DRAFT", 6);
        UUID cancelled = createEvent(orgA(), t + " cancelled", "PUBLISHED", 6);
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        insertEvent(t + " expired", "PUBLISHED", A, Instant.now().minus(Duration.ofDays(3)), Instant.now().minus(Duration.ofDays(2)));
        JsonNode p0 = getJson("/api/event?q=" + t + "&page=0&size=20");
        JsonNode p1 = getJson("/api/event?q=" + t + "&page=1&size=20");
        assertThat(p0.get("content").size()).isEqualTo(20);
        assertThat(p1.get("content").size()).isEqualTo(5);
        Set<String> ids = new HashSet<>();
        for (JsonNode e : p0.get("content")) ids.add(e.get("eventId").asText());
        for (JsonNode e : p1.get("content")) ids.add(e.get("eventId").asText());
        assertThat(ids).hasSize(25);
        for (JsonNode e : p0.get("content")) assertThat(e.get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(p0.get("totalElements").asLong()).isEqualTo(25);
        assertThat(p0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(p0.get("first").asBoolean()).isTrue();
        assertThat(p0.get("last").asBoolean()).isFalse();
        assertThat(p1.get("first").asBoolean()).isFalse();
        assertThat(p1.get("last").asBoolean()).isTrue();
    }

    @Test
    void TC_EVT_04_02_anonymousDetailOfDraftAndCancelledIs404WithoutPii() throws Exception {
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 5);
        UUID cancelled = createEvent(orgA(), tag(), "PUBLISHED", 5);
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        for (UUID id : List.of(draft, cancelled)) {
            MvcResult r = mvc.perform(get("/api/event/" + id)).andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).doesNotContain(A).doesNotContain("organizer").doesNotContain("cancelledBy");
        }
    }

    @Test
    void TC_EVT_04_03_publicVisibilityEndsExactlyAtEndsAt() throws Exception {
        String t = tag();
        Instant t0 = Instant.now().plus(Duration.ofDays(4)).truncatedTo(ChronoUnit.MICROS);
        UUID atT0 = insertEvent(t + " at", "PUBLISHED", A, t0.minus(Duration.ofHours(1)), t0);
        UUID later = insertEvent(t + " later", "PUBLISHED", A, t0.minus(Duration.ofHours(1)), t0.plus(1, ChronoUnit.MICROS));
        CLOCK.now = t0;
        JsonNode list = getJson("/api/event?q=" + t + "&page=0&size=10");
        assertThat(list.get("totalElements").asLong()).isEqualTo(1);
        assertThat(list.get("content").get(0).get("eventId").asText()).isEqualTo(later.toString());
        assertThat(getStatus("/api/event/" + atT0)).isEqualTo(404);
        assertThat(getStatus("/api/event/" + later)).isEqualTo(200);
    }

    @Test
    void TC_EVT_04_S2_pagingParametersAreClampedOrRejected() throws Exception {
        String t = tag();
        publishedBatch(t, 3, orgA());
        assertThat(getJson("/api/event?q=" + t + "&page=0&size=101").get("size").asInt()).isEqualTo(100);
        assertThat(getStatus("/api/event?page=-1&size=5")).isEqualTo(400);
        assertThat(getStatus("/api/event?page=0&size=0")).isEqualTo(400);
        assertThat(getStatus("/api/event?page=0&size=abc")).isEqualTo(400);
        JsonNode past = getJson("/api/event?q=" + t + "&page=9&size=2");
        assertThat(past.get("content").size()).isZero();
        assertThat(past.get("totalElements").asLong()).isEqualTo(3);
    }

    @Test
    void TC_EVT_04_S3_searchTreatsWildcardsLiterallyIgnoresCaseTrimsAndMatchesVenue() throws Exception {
        String t = tag();
        UUID pct = insertEvent(t + " 100% sure", "PUBLISHED", A, inDays(5), inDays(5).plusSeconds(3600));
        UUID und = insertEvent(t + " a_b", "PUBLISHED", A, inDays(5), inDays(5).plusSeconds(3600));
        UUID axb = insertEvent(t + " aXb", "PUBLISHED", A, inDays(5), inDays(5).plusSeconds(3600));
        UUID bs = insertEvent(t + " a\\b", "PUBLISHED", A, inDays(5), inDays(5).plusSeconds(3600));
        UUID rock = insertEvent(t + " rock fest", "PUBLISHED", A, inDays(5), inDays(5).plusSeconds(3600));
        db.update("UPDATE events SET venue = ' plain hall ' WHERE event_id = ?", rock);
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc(t + " 100%")))).containsExactly(pct.toString());
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc(t + " a_b")))).containsExactly(und.toString());
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc(t + " a\\b")))).containsExactly(bs.toString());
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc(t.toLowerCase() + " ROCK")))).containsExactly(rock.toString());
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc(" plain ")))).contains(rock.toString());
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc("_")))).doesNotContain(axb.toString());
        assertThat(getJson("/api/event?page=0&size=50&q=" + enc("%")).get("content")).isNotNull();
        assertThat(ids(getJson("/api/event?page=0&size=50&q=" + enc("%")))).doesNotContain(axb.toString(), rock.toString());
    }

    static String enc(String s) { return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8); }

    static List<String> ids(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("content").forEach(e -> out.add(e.get("eventId").asText()));
        return out;
    }

    @Test
    void TC_EVT_04_S4_filterTotalsMatchDataAndOrderIsStableAcrossPages() throws Exception {
        String t = tag();
        Instant same = inDays(20);
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            Instant start = i < 3 ? same : inDays(21 + i);
            ids.add(insertEvent((i < 7 ? t + " match " : t + " other ") + i, "PUBLISHED", A, start, start.plusSeconds(3600)));
        }
        JsonNode filtered = getJson("/api/event?q=" + enc(t + " match") + "&page=0&size=3");
        assertThat(filtered.get("totalElements").asLong()).isEqualTo(7);
        List<String> walk = new ArrayList<>();
        for (int p = 0; p < 3; p++) walk.addAll(ids(getJson("/api/event?q=" + enc(t + " match") + "&page=" + p + "&size=3")));
        assertThat(walk).hasSize(7).doesNotHaveDuplicates();
        List<String> first = new ArrayList<>(), second = new ArrayList<>();
        for (int p = 0; p < 3; p++) first.addAll(ids(getJson("/api/event?q=" + t + "&page=" + p + "&size=10")));
        for (int p = 0; p < 3; p++) second.addAll(ids(getJson("/api/event?q=" + t + "&page=" + p + "&size=10")));
        assertThat(first).hasSize(25).doesNotHaveDuplicates().isEqualTo(second);
    }

    @Test
    void TC_EVT_04_S5_draftIsVisibleToItsOwnerOnly() throws Exception {
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 5);
        assertThat(getStatus("/api/event/" + draft, orgA())).isEqualTo(200);
        assertThat(getStatus("/api/event/" + draft, orgB())).isEqualTo(404);
        assertThat(getStatus("/api/event/" + draft, admin())).isEqualTo(200);
    }

    @Test
    void TC_EVT_04_S6_publicResponseShapeHasNoOrganizerOrCancelActor() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        JsonNode e = getJson("/api/event/" + id);
        Set<String> names = new HashSet<>();
        e.fieldNames().forEachRemaining(names::add);
        assertThat(names).containsExactlyInAnyOrder("eventId", "name", "venue", "startsAt", "endsAt", "status", "description",
                "bannerUrl", "category", "salesStartAt", "salesEndAt", "createdAt", "cancelledAt", "cancelReason",
                "minPriceCents"); // BATCH-13 contract field (docs/api/ticketing-platform.md); organizer/cancel-actor stay excluded below
        assertThat(e.toString()).doesNotContain(A).doesNotContain("organizerId").doesNotContain("cancelledBy");
    }

    // ------------------------------------------------------------------------------------------------ EVT-05 manage

    record Own(String t, UUID a1, UUID a2, UUID b1, UUID b2) {}

    Own fxOwn() throws Exception {
        String t = tag();
        return new Own(t, createEvent(orgA(), t + " a1", "PUBLISHED", 5), createEvent(orgA(), t + " a2", "DRAFT", 6),
                createEvent(orgB(), t + " b1", "PUBLISHED", 7), createEvent(orgB(), t + " b2", "DRAFT", 8));
    }

    @Test
    void TC_EVT_05_01_organizerSeesOnlyOwnEventsInAnyStatus() throws Exception {
        Own o = fxOwn();
        JsonNode list = getJson("/api/manage/events?q=" + o.t() + "&page=0&size=10", orgA());
        assertThat(ids(list)).containsExactlyInAnyOrder(o.a1().toString(), o.a2().toString());
    }

    @Test
    void TC_EVT_05_02_buyerCannotListManagedEvents() throws Exception {
        MvcResult r = mvc.perform(get("/api/manage/events").with(user())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(r.getResponse().getContentAsString()).doesNotContain("eventId");
    }

    @Test
    void TC_EVT_05_03_adminSeesAllAndOrganizerCannotTouchAnotherOrganizersEvent() throws Exception {
        Own o = fxOwn();
        assertThat(getJson("/api/manage/events?q=" + o.t() + "&page=0&size=10", admin()).get("totalElements").asLong()).isEqualTo(4);
        assertThat(getStatus("/api/event/" + o.b2(), orgA())).isEqualTo(404);
        assertThat(patchStatus(o.b2(), orgA(), Map.of("name", "hijack"))).isEqualTo(404);
        assertThat(row(o.b2()).get("name")).isEqualTo(o.t() + " b2");
    }

    @Test
    void TC_EVT_05_S1_manageListOrdersByStartsAtDescThenIdDesc() throws Exception {
        String t = tag();
        Instant same = inDays(9);
        UUID x = insertEvent(t + " x", "PUBLISHED", A, same, same.plusSeconds(60));
        UUID y = insertEvent(t + " y", "PUBLISHED", A, same, same.plusSeconds(60));
        UUID later = insertEvent(t + " z", "PUBLISHED", A, inDays(12), inDays(12).plusSeconds(60));
        JsonNode p0 = getJson("/api/manage/events?q=" + t + "&page=0&size=2", orgA());
        JsonNode p1 = getJson("/api/manage/events?q=" + t + "&page=1&size=2", orgA());
        assertThat(p0.get("totalElements").asLong()).isEqualTo(3);
        List<String> all = new ArrayList<>(ids(p0));
        all.addAll(ids(p1));
        long tieHigh = db.queryForObject("SELECT id FROM events WHERE event_id = ?", Long.class, x);
        long tieLow = db.queryForObject("SELECT id FROM events WHERE event_id = ?", Long.class, y);
        UUID higher = tieHigh > tieLow ? x : y, lower = higher == x ? y : x;
        assertThat(all).containsExactly(later.toString(), higher.toString(), lower.toString());
    }

    @Test
    void TC_EVT_05_S3_statusAndTextFilterApplyBeforePaging() throws Exception {
        Own o = fxOwn();
        JsonNode r = getJson("/api/manage/events?status=DRAFT&q=" + o.t() + "&page=0&size=1", orgA());
        assertThat(r.get("totalElements").asLong()).isEqualTo(1);
        assertThat(ids(r)).containsExactly(o.a2().toString());
        assertThat(r.get("totalPages").asInt()).isEqualTo(1);
    }

    @Test
    void TC_EVT_05_S4_anonymousManageListIs401() throws Exception {
        assertThat(getStatus("/api/manage/events")).isEqualTo(401);
    }

    @Test
    void TC_EVT_05_S5_mixedCaseOrganizerIdStillMatchesTheOwner() throws Exception {
        String t = tag();
        UUID mixed = insertEvent(t + " mixed", "PUBLISHED", "Owner.A@Example.COM", inDays(5), inDays(5).plusSeconds(60));
        assertThat(ids(getJson("/api/manage/events?q=" + t + "&page=0&size=5", orgA()))).containsExactly(mixed.toString());
        assertThat(ids(getJson("/api/manage/events?q=" + t + "&page=0&size=5", orgB()))).isEmpty();
        assertThat(patchStatus(mixed, orgA(), Map.of("name", t + " renamed"))).isEqualTo(200);
        assertThat(row(mixed).get("organizer_id")).isEqualTo("Owner.A@Example.COM");
    }

    // ------------------------------------------------------------------------------------------------ EVT-06 update

    @Test
    void TC_EVT_06_01_patchOfNameOnlyChangesTheName() throws Exception {
        String t = tag();
        Map<String, Object> b = eventBody(t, inDays(10), inDays(10).plusSeconds(7200));
        b.put("salesStartAt", inDays(1).toString());
        b.put("salesEndAt", inDays(9).toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        UUID type = insertType(id, 5);
        insertTicket(id, type, "ISSUED", null);
        Map<String, Object> before = row(id);
        long tickets = db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, id);
        assertThat(patchStatus(id, orgA(), Map.of("name", t + " new"))).isEqualTo(200);
        Map<String, Object> after = row(id);
        assertThat(after.get("name")).isEqualTo(t + " new");
        for (String c : List.of("venue", "starts_at", "ends_at", "status", "organizer_id", "description", "category", "sales_start_at", "sales_end_at"))
            assertThat(after.get(c)).as(c).isEqualTo(before.get(c));
        assertThat(typesOf(id)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, id)).isEqualTo(tickets);
    }

    @Test
    void TC_EVT_06_02_foreignUpdateIs404AndNonPositiveWindowIs400() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        Map<String, Object> before = row(id);
        assertThat(patchStatus(id, orgB(), Map.of("name", "x"))).isEqualTo(404);
        Instant start = ((Timestamp) before.get("starts_at")).toInstant();
        assertThat(patchStatus(id, orgA(), Map.of("endsAt", start.toString()))).isEqualTo(400);
        assertThat(patchStatus(id, orgA(), Map.of("endsAt", start.minusSeconds(5).toString()))).isEqualTo(400);
        assertThat(row(id)).isEqualTo(before);
    }

    @Test
    void TC_EVT_06_03_datesAreLockedWhileHistoryExistsButOtherFieldsEdit() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 10);
        insertTicket(id, insertType(id, 3), "RESERVED", UUID.randomUUID());
        Map<String, Object> before = row(id);
        Instant s = ((Timestamp) before.get("starts_at")).toInstant(), e = ((Timestamp) before.get("ends_at")).toInstant();
        assertThat(patchStatus(id, orgA(), Map.of("startsAt", s.plusSeconds(3600).toString()))).isEqualTo(409);
        assertThat(patchStatus(id, orgA(), Map.of("endsAt", e.plusSeconds(3600).toString()))).isEqualTo(409);
        assertThat(row(id).get("starts_at")).isEqualTo(before.get("starts_at"));
        assertThat(row(id).get("ends_at")).isEqualTo(before.get("ends_at"));
        assertThat(patchStatus(id, orgA(), Map.of("name", "renamed", "description", "new"))).isEqualTo(200);
    }

    @Test
    void TC_EVT_06_S1_resendingTheSameInstantInAnyFormatIsNotADateChange() throws Exception {
        assertResendingTheSameInstantIsNotADateChange(createEvent(orgA(), tag(), "PUBLISHED", 10));
    }

    /**
     * BATCH-07 closure CLOSURE-07: the original variant used {@code OffsetDateTime.toString()}, which DROPS the ":00" seconds when
     * the second-of-minute is zero ("...T13:07+07:00"); the API's strict ISO parser then answered 400. The fixture truncates to whole
     * seconds, so the run failed whenever it created the event at second 00 (about 1 run in 60) - the observed intermittent failure.
     * This variant pins the minute boundary so the case is exercised deterministically; the production parser is unchanged.
     */
    @Test
    void TC_EVT_06_S1b_resendingTheSameInstantAtAZeroSecondBoundaryIsNotADateChange() throws Exception {
        Instant start = Instant.now().plus(Duration.ofDays(10)).truncatedTo(ChronoUnit.MINUTES);
        Map<String, Object> b = eventBody(tag(), start, start.plusSeconds(7200));
        b.put("status", "PUBLISHED");
        MvcResult r = postEvent(orgA(), b);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        assertResendingTheSameInstantIsNotADateChange(UUID.fromString(body(r).get("eventId").asText()));
    }

    private void assertResendingTheSameInstantIsNotADateChange(UUID id) throws Exception {
        insertTicket(id, insertType(id, 3), "ISSUED", null);
        Map<String, Object> before = row(id);
        Instant s = ((Timestamp) before.get("starts_at")).toInstant(), e = ((Timestamp) before.get("ends_at")).toInstant();
        java.time.format.DateTimeFormatter iso = java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME; // always prints seconds
        List<Map<String, Object>> variants = List.of(
                Map.of("startsAt", s.toString(), "endsAt", e.toString()),
                Map.of("startsAt", iso.format(s.atOffset(ZoneOffset.ofHours(7))), "endsAt", iso.format(e.atOffset(ZoneOffset.ofHours(7)))),
                Map.of("startsAt", s.plusNanos(789).toString(), "endsAt", e.plusNanos(123).toString()));
        int i = 0;
        for (Map<String, Object> v : variants) {
            Map<String, Object> req = new LinkedHashMap<>(v);
            req.put("name", "renamed-" + i++);
            assertThat(patchStatus(id, orgA(), req)).as(req.toString()).isEqualTo(200);
        }
        assertThat(row(id).get("starts_at")).isEqualTo(before.get("starts_at"));
        assertThat(row(id).get("ends_at")).isEqualTo(before.get("ends_at"));
    }

    @Test
    void TC_EVT_06_S2_anyHistoricalTicketStateLocksTheDates() throws Exception {
        UUID none = createEvent(orgA(), tag(), "PUBLISHED", 10);
        Instant s0 = ((Timestamp) row(none).get("starts_at")).toInstant();
        assertThat(patchStatus(none, orgA(), Map.of("startsAt", s0.plusSeconds(600).toString(), "endsAt", s0.plusSeconds(7800).toString()))).isEqualTo(200);
        // BATCH-04/V16: tickets.status is constrained to the domain values; "EXPIRED" is not one (expiry is modelled as CANCELLED), VOID is.
        for (String state : List.of("RESERVED", "VOID", "CANCELLED", "ISSUED", "REFUNDED", "TRANSFERRED")) {
            UUID id = createEvent(orgA(), tag(), "PUBLISHED", 10);
            insertTicket(id, insertType(id, 3), state, state.equals("RESERVED") ? UUID.randomUUID() : null);
            Instant s = ((Timestamp) row(id).get("starts_at")).toInstant();
            assertThat(patchStatus(id, orgA(), Map.of("startsAt", s.plusSeconds(600).toString()))).as(state).isEqualTo(409);
            assertThat(((Timestamp) row(id).get("starts_at")).toInstant()).as(state).isEqualTo(s);
        }
    }

    @Test
    void TC_EVT_06_S3_terminalOrExpiredEventsRejectEveryPatch() throws Exception {
        UUID cancelled = createEvent(orgA(), tag(), "PUBLISHED", 5);
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        UUID pub = createEvent(orgA(), tag(), "PUBLISHED", 2);
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 2);
        CLOCK.now = inDays(2).plusSeconds(7201);
        for (UUID id : List.of(cancelled, pub, draft)) {
            Map<String, Object> before = row(id);
            assertThat(patchStatus(id, orgA(), Map.of("name", "x"))).isEqualTo(409);
            assertThat(row(id)).isEqualTo(before);
        }
    }

    @Test
    void TC_EVT_06_S4_noSeparatePastLimitForStartsAtOnPatch() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        Instant past = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        assertThat(patchStatus(id, orgA(), Map.of("startsAt", past.toString()))).isEqualTo(200);
        assertThat(((Timestamp) row(id).get("starts_at")).toInstant()).isEqualTo(past);
    }

    @Test
    void TC_EVT_06_S5_shorteningEndsAtBelowSalesEndIsRejected() throws Exception {
        Map<String, Object> b = eventBody(tag(), inDays(10), inDays(10).plusSeconds(7200));
        b.put("salesStartAt", inDays(1).toString());
        b.put("salesEndAt", inDays(10).plusSeconds(3600).toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        Map<String, Object> before = row(id);
        assertThat(patchStatus(id, orgA(), Map.of("endsAt", inDays(10).plusSeconds(1800).toString()))).isEqualTo(400);
        assertThat(row(id)).isEqualTo(before);
    }

    @Test
    void TC_EVT_06_S6_legacyLongNameOnlyFailsWhenTheNameItselfChanges() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        String longName = "L".repeat(200);
        db.update("UPDATE events SET name = ? WHERE event_id = ?", longName, id);
        assertThat(patchStatus(id, orgA(), Map.of("description", "edited"))).isEqualTo(200);
        assertThat(row(id).get("name")).isEqualTo(longName);
        assertThat(patchStatus(id, orgA(), Map.of("name", "M".repeat(190)))).isEqualTo(400);
        assertThat(row(id).get("name")).isEqualTo(longName);
        assertThat(patchStatus(id, orgA(), Map.of("name", longName, "description", "again"))).isEqualTo(200);
    }

    // ------------------------------------------------------------------------------------------------ EVT-07 sales schedule

    @Test
    void TC_EVT_07_01_salesScheduleIsStoredExactly() throws Exception {
        Instant open = inDays(5), close = open.plusSeconds(7200), end = open.plus(Duration.ofHours(5));
        Map<String, Object> b = eventBody(tag(), open.plusSeconds(3600), end);
        b.put("salesStartAt", open.toString());
        b.put("salesEndAt", close.toString());
        MvcResult r = postEvent(orgA(), b);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        UUID id = UUID.fromString(body(r).get("eventId").asText());
        assertThat(((Timestamp) row(id).get("sales_start_at")).toInstant()).isEqualTo(open);
        assertThat(((Timestamp) row(id).get("sales_end_at")).toInstant()).isEqualTo(close);
        assertThat(getJson("/api/event/" + id).get("salesStartAt").asText()).isEqualTo(open.toString());
    }

    @Test
    void TC_EVT_07_02_invalidSalesScheduleIsRejectedAndKeepsTheOldOne() throws Exception {
        Instant open = inDays(2), close = inDays(3);
        Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(7200));
        b.put("salesStartAt", open.toString());
        b.put("salesEndAt", close.toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        Map<String, Object> before = row(id);
        assertThat(patchStatus(id, orgA(), Map.of("salesStartAt", inDays(1).toString()))).as("only open").isEqualTo(400);
        assertThat(patchStatus(id, orgA(), Map.of("salesEndAt", inDays(4).toString()))).as("only close").isEqualTo(400);
        assertThat(patchStatus(id, orgA(), Map.of("salesStartAt", inDays(4).toString(), "salesEndAt", inDays(3).toString()))).as("close<=open").isEqualTo(400);
        assertThat(patchStatus(id, orgA(), Map.of("salesStartAt", inDays(2).toString(), "salesEndAt", inDays(6).toString()))).as("close>endsAt").isEqualTo(400);
        assertThat(row(id).get("sales_start_at")).isEqualTo(before.get("sales_start_at"));
        assertThat(row(id).get("sales_end_at")).isEqualTo(before.get("sales_end_at"));
        // a single boundary on an event without a schedule is rejected as well
        UUID bare = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(patchStatus(bare, orgA(), Map.of("salesStartAt", inDays(1).toString()))).isEqualTo(400);
        assertThat(patchStatus(bare, orgA(), Map.of("salesEndAt", inDays(1).toString()))).isEqualTo(400);
        assertThat(row(bare).get("sales_start_at")).isNull();
    }

    @Test
    void TC_EVT_07_03_changingTheScheduleLeavesExistingHoldsUntouched() throws Exception {
        Map<String, Object> b = eventBody(tag(), inDays(6), inDays(6).plusSeconds(7200));
        b.put("salesStartAt", inDays(1).toString());
        b.put("salesEndAt", inDays(5).toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        UUID type = insertType(id, 5);
        UUID reservation = UUID.randomUUID();
        UUID ticket = insertTicket(id, type, "RESERVED", reservation);
        assertThat(patchStatus(id, orgA(), Map.of("salesStartAt", inDays(2).toString(), "salesEndAt", inDays(4).toString()))).isEqualTo(200);
        assertThat(db.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticket)).isEqualTo("RESERVED");
        // The reserve gate (09:59 / 10:00 / 12:00) and payment-in-TTL are exercised by EventLifecyclePostgresIT / ReservationPaymentFlowIT.
    }

    @Test
    void TC_EVT_07_S1_clearSalesScheduleSemantics() throws Exception {
        Map<String, Object> b = eventBody(tag(), inDays(6), inDays(6).plusSeconds(7200));
        b.put("salesStartAt", inDays(1).toString());
        b.put("salesEndAt", inDays(5).toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        assertThat(patchStatus(id, orgA(), Map.of("name", "kept"))).isEqualTo(200);
        assertThat(row(id).get("sales_start_at")).isNotNull();
        assertThat(patchStatus(id, orgA(), Map.of("clearSalesSchedule", true, "salesStartAt", inDays(1).toString(), "salesEndAt", inDays(2).toString()))).isEqualTo(400);
        assertThat(row(id).get("sales_start_at")).isNotNull();
        assertThat(patchStatus(id, orgA(), Map.of("clearSalesSchedule", true))).isEqualTo(200);
        assertThat(row(id).get("sales_start_at")).isNull();
        assertThat(row(id).get("sales_end_at")).isNull();
    }

    @Test
    void TC_EVT_07_S2_databaseRejectsAnInvalidSalesWindow() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        Instant end = ((Timestamp) row(id).get("ends_at")).toInstant();
        assertThatThrownBy(() -> db.update("UPDATE events SET sales_start_at = ? WHERE event_id = ?", ts(inDays(1)), id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update("UPDATE events SET sales_start_at = ?, sales_end_at = ? WHERE event_id = ?", ts(inDays(3)), ts(inDays(2)), id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update("UPDATE events SET sales_start_at = ?, sales_end_at = ? WHERE event_id = ?", ts(inDays(1)), ts(end.plusSeconds(1)), id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO events(name, starts_at, ends_at, status, sales_start_at, sales_end_at) VALUES ('x', ?, ?, 'DRAFT', ?, NULL)", ts(inDays(5)), ts(inDays(6)), ts(inDays(1)))).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(row(id).get("sales_start_at")).isNull();
    }

    @Test
    void TC_EVT_07_S3_endsAtCannotDropBelowTheSalesClose() throws Exception {
        Map<String, Object> b = eventBody(tag(), inDays(6), inDays(6).plusSeconds(7200));
        b.put("salesStartAt", inDays(1).toString());
        b.put("salesEndAt", inDays(6).plusSeconds(3600).toString());
        UUID id = UUID.fromString(body(postEvent(orgA(), b)).get("eventId").asText());
        Map<String, Object> before = row(id);
        assertThat(patchStatus(id, orgA(), Map.of("endsAt", inDays(6).plusSeconds(1800).toString()))).isEqualTo(400);
        assertThat(row(id)).isEqualTo(before);
    }

    // ------------------------------------------------------------------------------------------------ EVT-08 category

    @Test
    void TC_EVT_08_01_categoryFilterIsServerSideAndPaged() throws Exception {
        String t = tag();
        for (int i = 0; i < 25; i++) {
            Map<String, Object> b = eventBody(t + " m" + i, inDays(10 + i), inDays(10 + i).plusSeconds(3600));
            b.put("category", "MUSIC");
            assertThat(postEvent(orgA(), b).getResponse().getStatus()).isEqualTo(201);
        }
        for (int i = 0; i < 3; i++) {
            Map<String, Object> b = eventBody(t + " s" + i, inDays(10 + i), inDays(10 + i).plusSeconds(3600));
            b.put("category", "SPORTS");
            postEvent(orgA(), b);
        }
        JsonNode p0 = getJson("/api/event?category=MUSIC&q=" + t + "&page=0&size=20");
        JsonNode p1 = getJson("/api/event?category=MUSIC&q=" + t + "&page=1&size=20");
        assertThat(p0.get("content").size()).isEqualTo(20);
        assertThat(p1.get("content").size()).isEqualTo(5);
        assertThat(p0.get("totalElements").asLong()).isEqualTo(25);
        for (JsonNode e : p0.get("content")) assertThat(e.get("category").asText()).isEqualTo("MUSIC");
        for (JsonNode e : p1.get("content")) assertThat(e.get("category").asText()).isEqualTo("MUSIC");
    }

    @Test
    void TC_EVT_08_02_unknownOrLowercaseCategoryIs400OnCreateFilterAndPatch() throws Exception {
        long before = db.queryForObject("SELECT count(*) FROM events", Long.class);
        for (String bad : List.of("UNKNOWN", "music")) {
            Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
            b.put("category", bad);
            assertThat(postEvent(orgA(), b).getResponse().getStatus()).as("POST " + bad).isEqualTo(400);
            assertThat(getStatus("/api/event?category=" + bad + "&page=0&size=5")).as("GET " + bad).isEqualTo(400);
        }
        assertThat(db.queryForObject("SELECT count(*) FROM events", Long.class)).isEqualTo(before);
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        for (String bad : List.of("UNKNOWN", "music"))
            assertThat(patchStatus(id, orgA(), Map.of("category", bad))).as("PATCH " + bad).isEqualTo(400);
        assertThat(row(id).get("category")).isEqualTo("OTHER");
    }

    @Test
    void TC_EVT_08_03_changingTheFilterRequestsPageZeroFromTheServer() throws Exception {
        // Server contract: page and filter are evaluated together, so a page-0 request for the narrowed filter returns the
        // narrowed result with correct totals. The browser behaviour (reset to page 1 on filter change, URL state, no client
        // side filtering) is asserted by "catalog URL state" in frontend/tests/batch03-web.live.spec.mjs.
        String t = tag();
        for (int i = 0; i < 13; i++) {
            Map<String, Object> b = eventBody(t + " m" + i, inDays(10 + i), inDays(10 + i).plusSeconds(3600));
            b.put("category", i == 0 ? "ARTS" : "MUSIC");
            postEvent(orgA(), b);
        }
        assertThat(getJson("/api/event?category=MUSIC&q=" + t + "&page=1&size=10").get("content").size()).isEqualTo(2);
        JsonNode narrowed = getJson("/api/event?category=ARTS&q=" + t + "&page=0&size=10");
        assertThat(narrowed.get("content").size()).isEqualTo(1);
        assertThat(narrowed.get("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void TC_EVT_08_S1_categoryDefaultsToOtherAndCanBeChanged() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        assertThat(row(id).get("category")).isEqualTo("OTHER");
        assertThat(patchStatus(id, orgA(), Map.of("category", "SEMINAR"))).isEqualTo(200);
        assertThat(row(id).get("category")).isEqualTo("SEMINAR");
    }

    @Test
    void TC_EVT_08_S2_manageCategoryFilterKeepsOwnershipScope() throws Exception {
        String t = tag();
        for (String who : List.of("A", "B")) {
            Map<String, Object> b = eventBody(t + " " + who, inDays(5), inDays(5).plusSeconds(3600));
            b.put("category", "COMMUNITY");
            assertThat(postEvent(who.equals("A") ? orgA() : orgB(), b).getResponse().getStatus()).isEqualTo(201);
        }
        JsonNode mine = getJson("/api/manage/events?category=COMMUNITY&q=" + t + "&page=0&size=10", orgA());
        assertThat(mine.get("totalElements").asLong()).isEqualTo(1);
        assertThat(getJson("/api/manage/events?category=COMMUNITY&q=" + t + "&page=0&size=10", admin()).get("totalElements").asLong()).isEqualTo(2);
    }

    // ------------------------------------------------------------------------------------------------ EVT-09 banner URL

    @Test
    void TC_EVT_09_S1_unsafeBannerUrlsAreRejected() throws Exception {
        String t = tag();
        for (String bad : List.of("data:image/png;base64,AAAA", "file:///etc/passwd", "ftp://host/x.png", "http://evil.example/x.png",
                "//host/x.png", "javascript:alert(1)", "https://cdn.example/" + "a".repeat(501))) {
            Map<String, Object> b = eventBody(t, inDays(5), inDays(5).plusSeconds(3600));
            b.put("bannerUrl", bad);
            assertThat(postEvent(orgA(), b).getResponse().getStatus()).as(bad.substring(0, Math.min(30, bad.length()))).isEqualTo(400);
        }
        assertThat(eventsNamed(t)).isZero();
        UUID id = createEvent(orgA(), t + "p", "PUBLISHED", 5);
        assertThat(patchStatus(id, orgA(), Map.of("bannerUrl", "javascript:alert(1)"))).isEqualTo(400);
        assertThat(row(id).get("banner_url")).isNull();
    }

    @Test
    void TC_EVT_09_S2_httpsAndAppImagePathsAreAccepted() throws Exception {
        Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
        b.put("bannerUrl", "https://cdn.example/x.png");
        MvcResult r = postEvent(orgA(), b);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(r).get("bannerUrl").asText()).isEqualTo("https://cdn.example/x.png");
        UUID id = UUID.fromString(body(r).get("eventId").asText());
        String path = "/api/event-images/" + UUID.randomUUID();
        assertThat(patchStatus(id, orgA(), Map.of("bannerUrl", path))).isEqualTo(200);
        assertThat(row(id).get("banner_url")).isEqualTo(path);
    }

    @Test
    void TC_EVT_09_S3_legacyHttpBannerIsHiddenButNeverRewrittenInTheDatabase() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        String legacy = "http://old.example/banner.png";
        db.update("UPDATE events SET banner_url = ? WHERE event_id = ?", legacy, id);
        assertThat(patchStatus(id, orgA(), Map.of("name", "renamed"))).isEqualTo(200);
        assertThat(patchStatus(id, orgA(), Map.of("bannerUrl", legacy))).isEqualTo(200);
        assertThat(row(id).get("banner_url")).isEqualTo(legacy);
        assertThat(getJson("/api/event/" + id).get("bannerUrl").isNull()).isTrue();
    }

    @Test
    void TC_EVT_09_S5_savingAnHttpsBannerPerformsNoOutboundRequest() throws Exception {
        // The banner is only syntax-checked (HTTPS URL or application path). The URL points at an address that is reserved
        // for documentation (RFC 5737): if the server tried to fetch it, the request would hang/fail instead of returning at once.
        Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
        b.put("bannerUrl", "https://192.0.2.1/never-fetched.png");
        long t0 = System.nanoTime();
        assertThat(postEvent(orgA(), b).getResponse().getStatus()).isEqualTo(201);
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(3));
        String src = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java"));
        assertThat(src).doesNotContain("HttpClient").doesNotContain("RestTemplate").doesNotContain("openConnection").doesNotContain("WebClient");
    }

    // ------------------------------------------------------------------------------------------------ TYP-01 ticket types

    UUID publishedEvent() throws Exception { return createEvent(orgA(), tag(), "PUBLISHED", 20); }

    @Test
    void TC_TYP_01_01_ticketTypeIsCreatedWithCountersAtZero() throws Exception {
        UUID id = publishedEvent();
        Map<String, Object> b = typeBody("VIP", 5000000, 10);
        b.put("maxEntries", 2);
        b.put("bundleSize", 2);
        MvcResult r = postType(id, orgA(), b);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode n = body(r);
        assertThat(n.get("issuedCount").asInt()).isZero();
        assertThat(n.get("remaining").asInt()).isEqualTo(10);
        Map<String, Object> db = this.db.queryForMap("SELECT * FROM ticket_types WHERE event_id = ?", id);
        assertThat(db.get("price_cents")).isEqualTo(5000000L);
        assertThat(db.get("reserved_count")).isEqualTo(0);
        assertThat(db.get("max_entries")).isEqualTo(2);
        assertThat(db.get("bundle_size")).isEqualTo(2);
    }

    @Test
    void TC_TYP_01_02_invalidTicketTypeInputIsRejectedWithoutClamping() throws Exception {
        UUID id = publishedEvent();
        Instant from = Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS);
        List<Map<String, Object>> bad = new ArrayList<>();
        bad.add(typeBody("q0", 1000, 0));
        Map<String, Object> me = typeBody("me", 1000, 5); me.put("maxEntries", 51); bad.add(me);
        Map<String, Object> bs = typeBody("bs", 1000, 50); bs.put("bundleSize", 21); bad.add(bs);
        Map<String, Object> rev = typeBody("rev", 1000, 5); rev.put("validFrom", from.toString()); rev.put("validUntil", from.minusSeconds(5).toString()); bad.add(rev);
        Map<String, Object> eq = typeBody("eq", 1000, 5); eq.put("validFrom", from.toString()); eq.put("validUntil", from.toString()); bad.add(eq);
        Map<String, Object> bq = typeBody("bq", 1000, 3); bq.put("bundleSize", 4); bad.add(bq);
        for (Map<String, Object> b : bad)
            assertThat(postType(id, orgA(), b).getResponse().getStatus()).as(String.valueOf(b.get("name"))).isEqualTo(400);
        assertThat(typesOf(id)).isZero();
    }

    @Test
    void TC_TYP_01_03_foreignOrganizerCannotCreateTypes() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, orgB(), typeBody("X", 1000, 5)).getResponse().getStatus()).isEqualTo(404);
        assertThat(typesOf(id)).isZero();
    }

    @Test
    void TC_TYP_01_S1_missingPriceIs400() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, orgA(), typeBody("NoPrice", null, 5)).getResponse().getStatus()).isEqualTo(400);
        assertThat(typesOf(id)).isZero();
    }

    @Test
    void TC_TYP_01_S2_zeroPriceIsFreeAndNegativeIsRejected() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, orgA(), typeBody("Free", 0, 5)).getResponse().getStatus()).isEqualTo(201);
        assertThat(postType(id, orgA(), typeBody("Neg", -1, 5)).getResponse().getStatus()).isEqualTo(400);
        assertThat(typesOf(id)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT price_cents FROM ticket_types WHERE event_id = ?", Long.class, id)).isZero();
    }

    @Test
    void TC_TYP_01_S3_priceUpperBoundIsFloorOfMaxSafeIntegerOverTen() throws Exception {
        UUID id = publishedEvent();
        long limit = (9007199254740991L) / 10;
        assertThat(postType(id, orgA(), typeBody("Max", limit, 10)).getResponse().getStatus()).isEqualTo(201);
        assertThat(postType(id, orgA(), typeBody("Over", limit + 1, 10)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postType(id, orgA(), typeBody("Frac", 100.5, 10)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postType(id, orgA(), typeBody("Str", "1000", 10)).getResponse().getStatus()).isEqualTo(400);
        assertThat(db.queryForObject("SELECT price_cents FROM ticket_types WHERE event_id = ?", Long.class, id)).isEqualTo(limit);
        assertThat(typesOf(id)).isEqualTo(1);
    }

    @Test
    void TC_TYP_01_S4_nameLimitIs120CodePointsAndBlankIsRejected() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, orgA(), typeBody(emoji(120), 1000, 5)).getResponse().getStatus()).isEqualTo(201);
        assertThat(postType(id, orgA(), typeBody(emoji(121), 1000, 5)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postType(id, orgA(), typeBody("", 1000, 5)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postType(id, orgA(), typeBody("   ", 1000, 5)).getResponse().getStatus()).isEqualTo(400);
        assertThat(typesOf(id)).isEqualTo(1);
    }

    @Test
    void TC_TYP_01_S5_entriesAndBundleDefaultToOne() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, orgA(), typeBody("Def", 1000, 5)).getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> row = db.queryForMap("SELECT max_entries, bundle_size FROM ticket_types WHERE event_id = ?", id);
        assertThat(row.get("max_entries")).isEqualTo(1);
        assertThat(row.get("bundle_size")).isEqualTo(1);
        Map<String, Object> zero = typeBody("Zero", 1000, 5);
        zero.put("maxEntries", 0);
        assertThat(postType(id, orgA(), zero).getResponse().getStatus()).isEqualTo(400);
        assertThat(typesOf(id)).isEqualTo(1);
    }

    @Test
    void TC_TYP_01_S6_ticketTypesCannotBeAddedToTerminalOrExpiredEvents() throws Exception {
        UUID cancelled = publishedEvent();
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        UUID pub = createEvent(orgA(), tag(), "PUBLISHED", 2);
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 2);
        CLOCK.now = inDays(2).plusSeconds(7201);
        for (UUID id : List.of(cancelled, pub, draft)) {
            assertThat(postType(id, orgA(), typeBody("Late", 1000, 5)).getResponse().getStatus()).isEqualTo(409);
            assertThat(typesOf(id)).isZero();
        }
    }

    @Test
    void TC_TYP_01_S7_buyerIs403AndAnonymousIs401() throws Exception {
        UUID id = publishedEvent();
        assertThat(postType(id, user(), typeBody("X", 1000, 5)).getResponse().getStatus()).isEqualTo(403);
        assertThat(postType(id, null, typeBody("X", 1000, 5)).getResponse().getStatus()).isEqualTo(401);
        assertThat(typesOf(id)).isZero();
    }

    @Test
    void TC_TYP_01_S8_databaseRejectsEachNewCheckConstraint() throws Exception {
        UUID id = publishedEvent();
        String base = "INSERT INTO ticket_types(event_id, name, price_cents, quota, valid_from, valid_until, max_entries, bundle_size, issued_count, reserved_count) VALUES (?, 'x', ?, ?, ?, ?, ?, ?, ?, ?)";
        Timestamp f = ts(Instant.now()), u = ts(Instant.now().plusSeconds(3600));
        assertThatThrownBy(() -> db.update(base, id, -1, 5, f, u, 1, 1, 0, 0)).as("price").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, -1, f, u, 1, 1, 0, 0)).as("quota").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, f, 1, 1, 0, 0)).as("window").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 0, 1, 0, 0)).as("max_entries low").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 51, 1, 0, 0)).as("max_entries high").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 1, 0, 0, 0)).as("bundle low").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 1, 21, 0, 0)).as("bundle high").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 1, 1, 3, 3)).as("issued+reserved>quota").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update(base, id, 1, 5, f, u, 1, 1, 0, -1)).as("reserved<0").isInstanceOf(DataIntegrityViolationException.class);
        assertThat(typesOf(id)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ DB / OWN

    @Test
    void TC_DB_05_legacyCancelledEventKeepsNullMetadataAndStaysWritable() throws Exception {
        UUID id = insertEvent(tag(), "CANCELLED", A, inDays(5), inDays(6));
        assertThat(row(id).get("cancelled_at")).isNull();
        assertThat(row(id).get("cancel_reason")).isNull();
        assertThat(row(id).get("cancelled_by")).isNull();
        assertThat(getStatus("/api/event/" + id)).isEqualTo(404);
        assertThat(db.update("UPDATE events SET description = 'unrelated' WHERE event_id = ?", id)).isEqualTo(1);
        assertThat(row(id).get("cancelled_at")).isNull();
        assertThat(getStatus("/api/event/" + id, orgA())).isEqualTo(200);
    }

    @Test
    void TC_DB_07_mixedCaseOrganizerIdIsNotRewrittenAndStillMatches() throws Exception {
        String t = tag();
        UUID id = insertEvent(t, "PUBLISHED", "OWNER.a@EXAMPLE.com", inDays(5), inDays(6));
        assertThat(ids(getJson("/api/manage/events?q=" + t + "&page=0&size=3", orgA()))).containsExactly(id.toString());
        assertThat(row(id).get("organizer_id")).isEqualTo("OWNER.a@EXAMPLE.com");
    }

    @Test
    void TC_DB_10_timestampsRoundTripAtMicrosecondPrecision() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 10);
        Instant base = inDays(10).truncatedTo(ChronoUnit.MICROS);
        // The API truncates to micros (stable value); PostgreSQL timestamptz keeps exactly 6 fractional digits.
        for (int nanos : new int[]{0, 499, 500, 999}) {
            Instant sent = base.plusNanos(nanos);
            assertThat(patchStatus(id, orgA(), Map.of("startsAt", sent.toString(), "endsAt", base.plusSeconds(3600).toString()))).isEqualTo(200);
            Instant stored = ((Timestamp) row(id).get("starts_at")).toInstant();
            assertThat(stored).as("nanos=" + nanos).isEqualTo(sent.truncatedTo(ChronoUnit.MICROS));
            assertThat(stored.getNano() % 1000).isZero();
            assertThat(getJson("/api/event/" + id).get("startsAt").asText()).isEqualTo(stored.toString());
        }
    }

    @Test
    void TC_DB_11_longTextAndLegacyBannerSurviveByteForByte() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
        String name = "Ünï" + "x".repeat(150) + emoji(5), desc = "d\n\t" + "é".repeat(3000), banner = "http://legacy.example/a%20b.png?x=1&y=2";
        db.update("UPDATE events SET name = ?, description = ?, banner_url = ? WHERE event_id = ?", name, desc, banner, id);
        assertThat(patchStatus(id, orgA(), Map.of("category", "ARTS"))).isEqualTo(200);
        Map<String, Object> r = row(id);
        assertThat(r.get("name")).isEqualTo(name);
        assertThat(r.get("description")).isEqualTo(desc);
        assertThat(r.get("banner_url")).isEqualTo(banner);
        assertThat(((String) r.get("name")).getBytes(java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void TC_OWN_01_ownerEmailComesFromTheTokenTrimmedAndLowercased() throws Exception {
        MvcResult r = postEvent(as("  Mixed.Case@Example.COM ", "ORGANIZER"), eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600)));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(row(UUID.fromString(body(r).get("eventId").asText())).get("organizer_id")).isEqualTo("mixed.case@example.com");
    }

    @Test
    void TC_OWN_02_adminCreatedEventBelongsToTheAdmin() throws Exception {
        UUID id = createEvent(admin(), tag(), "PUBLISHED", 5);
        assertThat(row(id).get("organizer_id")).isEqualTo(ADM);
        assertThat(patchStatus(id, orgA(), Map.of("name", "x"))).isEqualTo(404);
        assertThat(getJson("/api/manage/events?q=" + row(id).get("name") + "&page=0&size=5", orgA()).get("totalElements").asLong()).isZero();
    }

    @Test
    void TC_OWN_03_eventWithoutOwnerIsManageableByAdminOnly() throws Exception {
        UUID id = insertEvent(tag(), "PUBLISHED", null, inDays(5), inDays(6));
        assertThat(patchStatus(id, orgA(), Map.of("name", "x"))).isEqualTo(404);
        assertThat(patchStatus(id, admin(), Map.of("name", "adminrename"))).isEqualTo(200);
        assertThat(row(id).get("name")).isEqualTo("adminrename");
    }

    // ------------------------------------------------------------------------------------------------ regression / error contract

    @Test
    void TC_ERR_03_exceptionToStatusMappingForEventAndTicketTypeEntryPoints() throws Exception {
        UUID id = publishedEvent();
        assertThat(getStatus("/api/event/" + UUID.randomUUID())).as("unknown event").isEqualTo(404);
        assertThat(getStatus("/api/event/not-a-uuid")).as("malformed id").isEqualTo(400);
        assertThat(patchStatus(UUID.randomUUID(), admin(), Map.of("name", "x"))).as("patch unknown").isEqualTo(404);
        assertThat(patchStatus(id, orgA(), Map.of("startsAt", "nonsense"))).as("bad instant").isEqualTo(400);
        assertThat(postType(id, orgA(), typeBody("", 1, 1)).getResponse().getStatus()).as("validation").isEqualTo(400);
        UUID cancelled = publishedEvent();
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        assertThat(postType(cancelled, orgA(), typeBody("T", 1, 1)).getResponse().getStatus()).as("rule of state").isEqualTo(409);
        for (MvcResult r : List.of(mvc.perform(get("/api/event/" + UUID.randomUUID())).andReturn(), postType(cancelled, orgA(), typeBody("T", 1, 1)))) {
            JsonNode n = body(r);
            assertThat(n.has("timestamp") && n.has("status") && n.has("error") && n.has("message")).isTrue();
            assertThat(r.getResponse().getContentAsString()).doesNotContain("Exception").doesNotContain("at com.ticketing");
        }
    }

    @Test
    void TC_CONC_03_concurrentCancelAndRenameNeverResurrectTheEvent() throws Exception {
        for (int round = 0; round < 15; round++) {
            UUID id = createEvent(orgA(), tag(), "PUBLISHED", 5);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            var start = new java.util.concurrent.CountDownLatch(1);
            var cancel = pool.submit(() -> { start.await(); return patchStatus(id, orgA(), Map.of("status", "CANCELLED", "cancelReason", "race")); });
            var rename = pool.submit(() -> { start.await(); return patchStatus(id, orgA(), Map.of("name", "renamed")); });
            start.countDown();
            assertThat(cancel.get()).isEqualTo(200);
            assertThat(rename.get()).isIn(200, 409);
            pool.shutdown();
            assertThat(statusOf(id)).as("round " + round).isEqualTo("CANCELLED");
            assertThat(row(id).get("cancel_reason")).isEqualTo("race");
        }
    }

    // ------------------------------------------------------------------------------------------------ authority, reserve gate, banner flag

    int uploadStatus(RequestPostProcessor who) throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", new byte[]{1, 2, 3});
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/manage/event-images").file(file).with(who))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void TC_AUTH_06_revokedLockedOrUnreachableIdentityNeverReachesManagementRoutesOrWritesImages() throws Exception {
        long images = db.queryForObject("SELECT count(*) FROM event_images", Long.class);
        // role revoked: Identity now says USER only
        when(authority.resolve(any(Jwt.class))).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        for (RequestPostProcessor who : List.of(orgA(), admin())) {
            assertThat(getStatus("/api/manage/events", who)).as("revoked list").isEqualTo(403);
            assertThat(uploadStatus(who)).as("revoked upload").isEqualTo(403);
        }
        // account LOCKED
        when(authority.resolve(any(Jwt.class))).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Account is unavailable"));
        assertThat(getStatus("/api/manage/events", orgA())).as("locked list").isEqualTo(403);
        assertThat(uploadStatus(orgA())).as("locked upload").isEqualTo(403);
        // Identity failure: fail closed with 503
        when(authority.resolve(any(Jwt.class))).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(getStatus("/api/manage/events", admin())).as("identity down list").isEqualTo(503);
        assertThat(uploadStatus(admin())).as("identity down upload").isEqualTo(503);
        assertThat(db.queryForObject("SELECT count(*) FROM event_images", Long.class)).isEqualTo(images);
    }

    @Test
    void TC_AUTH_07_draftAndCancelledReadsFollowTheCurrentAuthorityOfTheOwner() throws Exception {
        UUID draft = createEvent(orgA(), tag(), "DRAFT", 5);
        UUID cancelled = createEvent(orgA(), tag(), "PUBLISHED", 5);
        patchStatus(cancelled, orgA(), Map.of("status", "CANCELLED", "cancelReason", "x"));
        for (UUID id : List.of(draft, cancelled)) {
            assertThat(getStatus("/api/event/" + id, orgA())).as("active owner detail").isEqualTo(200);
            assertThat(getStatus("/api/event/" + id + "/ticket-types", orgA())).as("active owner types").isEqualTo(200);
        }
        when(authority.resolve(any(Jwt.class))).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true)); // organizer role revoked
        for (UUID id : List.of(draft, cancelled)) {
            MvcResult r = mvc.perform(req("/api/event/" + id, orgA())).andReturn();
            assertThat(r.getResponse().getStatus()).as("revoked owner detail").isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).doesNotContain(A);
            assertThat(getStatus("/api/event/" + id + "/ticket-types", orgA())).as("revoked owner types").isEqualTo(404);
        }
        when(authority.resolve(any(Jwt.class))).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        for (UUID id : List.of(draft, cancelled)) {
            MvcResult r = mvc.perform(req("/api/event/" + id, orgA())).andReturn();
            assertThat(r.getResponse().getStatus()).as("identity down detail (fail closed)").isIn(404, 503);
            assertThat(r.getResponse().getContentAsString()).doesNotContain("\"name\"").doesNotContain(A);
            int types = getStatus("/api/event/" + id + "/ticket-types", orgA());
            assertThat(types).isIn(404, 503);
        }
    }

    @Test
    void TC_EVT_04_S7_anEndedEventCannotBeReservedAndLeavesNoTicketRows() throws Exception {
        UUID id = createEvent(orgA(), tag(), "PUBLISHED", 2);
        UUID type = UUID.fromString(body(postType(id, orgA(), typeBody("T", 1000, 5))).get("ticketTypeId").asText());
        CLOCK.now = inDays(2).plusSeconds(7201); // after endsAt
        MvcResult r = mvc.perform(post("/api/ticket-types/" + type + "/reservations").with(user()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("quantity", 1, "holderName", "B", "holderEmail", USR)))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isIn(409, 404);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, id)).isZero();
        assertThat(db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, type)).isZero();
    }

    @Test
    void localHttpBannerIsRejectedByTheDefaultConfiguration() throws Exception {
        // Part of TC-EVT-09-S4 (flag OFF, the default). The flag-ON half is CanonicalEventImageIT#TC_EVT_09_S4_*.
        Map<String, Object> b = eventBody(tag(), inDays(5), inDays(5).plusSeconds(3600));
        b.put("bannerUrl", "http://localhost:8091/api/event-images/" + UUID.randomUUID());
        assertThat(postEvent(orgA(), b).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void TC_REG_07_couponAndGuestRuleErrorsKeepTheirExistingConflictStatus() throws Exception {
        UUID id = publishedEvent();
        UUID type = UUID.fromString(body(postType(id, orgA(), typeBody("T", 1000, 5))).get("ticketTypeId").asText());
        String url = "/api/manage/events/" + id + "/coupons";
        java.util.function.Function<Map<String, Object>, Integer> coupon = b -> {
            try {
                return mvc.perform(post(url).with(orgA()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(b))).andReturn().getResponse().getStatus();
            } catch (Exception e) { throw new IllegalStateException(e); }
        };
        assertThat(coupon.apply(Map.of("code", "OK10", "type", "PERCENT", "value", 10))).as("valid coupon").isEqualTo(201);
        assertThat(coupon.apply(Map.of("code", "OK10", "type", "PERCENT", "value", 10))).as("duplicate code").isEqualTo(409);
        assertThat(coupon.apply(Map.of("code", "ab", "type", "PERCENT", "value", 10))).as("code too short (service rule)").isEqualTo(409);
        assertThat(coupon.apply(Map.of("code", "OVER", "type", "PERCENT", "value", 101))).as("percent above 100 (service rule)").isEqualTo(409);
        String guests = "/api/manage/events/" + id + "/guests";
        int badEmail = mvc.perform(post(guests).with(orgA()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                Map.of("ticketTypeId", type, "guests", List.of(Map.of("name", "G", "email", "g@example.com"), Map.of("name", "H", "email", "no-at-sign"))))))
                .andReturn().getResponse().getStatus();
        assertThat(badEmail).as("guest request validation stays a 400 at the web layer").isEqualTo(400);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, id)).as("nothing issued by a rejected request").isZero();
    }
}
