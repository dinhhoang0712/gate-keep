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
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TC-RES-04-03 (rate-limit clause) / R04-10: the PRODUCTION {@code RateLimitFilter} in the real Spring Security chain, driven over
 * MockMvc against PostgreSQL. The default limit (10 reserve requests / window / IP) is NOT changed; only the window length is
 * shortened so "requests proceed after the window" can be observed. The production limiter reads the system clock, so the
 * window is waited out rather than faked. Each test uses its own remote address so counters never leak between tests.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.rate-limit.window-seconds=4",
        "ticketing.rate-limit.trust-forwarded-for=false",
        "ticketing.require-verified-email=true"
})
class Batch04RateLimitIT {

    static final String ORG = "organizer.rl@example.com";
    static final long WINDOW_MS = 4_000;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void authority() {
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> new CurrentAuthority("ACTIVE", ((Jwt) i.getArgument(0)).getClaimAsStringList("roles"), true));
    }

    static RequestPostProcessor as(String email, String role) {
        return jwt().jwt(j -> j.subject(email).claim("email", email).claim("roles", List.of(role))).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    static RequestPostProcessor from(String ip) { return r -> { r.setRemoteAddr(ip); return r; }; }

    static String email() { return "rl-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com"; }

    UUID bigType(int quota) throws Exception {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("name", "RL " + UUID.randomUUID()); e.put("venue", "Hall");
        e.put("startsAt", Instant.now().plus(Duration.ofDays(10)).truncatedTo(ChronoUnit.SECONDS).toString());
        e.put("endsAt", Instant.now().plus(Duration.ofDays(10)).plusSeconds(7200).truncatedTo(ChronoUnit.SECONDS).toString());
        e.put("description", "d"); e.put("status", "PUBLISHED");
        MvcResult ev = mvc.perform(post("/api/event").with(as(ORG, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(e))).andReturn();
        UUID eventId = UUID.fromString(json.readTree(ev.getResponse().getContentAsString()).get("eventId").asText());
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", "T"); t.put("priceCents", 1_000); t.put("quota", quota);
        t.put("validFrom", Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS).toString());
        t.put("validUntil", Instant.now().plus(Duration.ofDays(20)).truncatedTo(ChronoUnit.SECONDS).toString());
        t.put("bundleSize", 1);
        MvcResult tt = mvc.perform(post("/api/event/" + eventId + "/ticket-types").with(as(ORG, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(t))).andReturn();
        return UUID.fromString(json.readTree(tt.getResponse().getContentAsString()).get("ticketTypeId").asText());
    }

    MvcResult reserve(String ip, String owner, UUID type, int qty, String forwardedFor) throws Exception {
        var req = post("/api/ticket-types/" + type + "/reservations").with(as(owner, "USER")).with(from(ip)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + qty + ",\"holderName\":\"H\",\"holderEmail\":\"h@example.com\"}");
        if (forwardedFor != null) req.header("X-Forwarded-For", forwardedFor);
        return mvc.perform(req).andReturn();
    }

    long tickets(UUID type) { return db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=?", Long.class, type); }
    int reserved(UUID type) { return db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, type); }
    long outbox() { return db.queryForObject("SELECT count(*) FROM outbox_events", Long.class); }

    @Test
    void R04_10_theElevenththRequestWithinTheWindowIs429WithNoMutationAndOtherIpsAreIndependent() throws Exception {
        UUID type = bigType(200);
        String ip = "10.20.0.1";
        for (int i = 1; i <= 10; i++) {
            assertThat(reserve(ip, email(), type, 1, null).getResponse().getStatus()).as("request %d passes the gate", i).isEqualTo(201);
        }
        long ticketsBefore = tickets(type); int reservedBefore = reserved(type); long outboxBefore = outbox();
        MvcResult limited = reserve(ip, email(), type, 1, null);
        assertThat(limited.getResponse().getStatus()).as("request 11 in the window").isEqualTo(429);
        assertThat(limited.getResponse().getHeader("Retry-After")).as("rate-limit 429 carries Retry-After").isNotNull();
        assertThat(limited.getResponse().getContentAsString()).contains("Too many requests");
        assertThat(tickets(type)).as("no ticket created by a rate-limited request").isEqualTo(ticketsBefore);
        assertThat(reserved(type)).isEqualTo(reservedBefore);
        assertThat(outbox()).as("no outbox row written by a rate-limited request").isEqualTo(outboxBefore);

        // an independent client address has its own bucket
        assertThat(reserve("10.20.0.2", email(), type, 1, null).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void R04_10_untrustedForwardedForCannotBeUsedToPickAnotherBucket() throws Exception {
        UUID type = bigType(200);
        String ip = "10.20.0.3";
        for (int i = 0; i < 10; i++) assertThat(reserve(ip, email(), type, 1, "198.51.100." + i).getResponse().getStatus()).isEqualTo(201);
        for (int i = 0; i < 3; i++) {
            assertThat(reserve(ip, email(), type, 1, "203.0.113." + i).getResponse().getStatus())
                    .as("a fresh X-Forwarded-For must not give a fresh bucket").isEqualTo(429);
        }
    }

    @Test
    void R04_10_requestsProceedAgainAfterTheWindow() throws Exception {
        UUID type = bigType(200);
        String ip = "10.20.0.4";
        for (int i = 0; i < 10; i++) reserve(ip, email(), type, 1, null);
        assertThat(reserve(ip, email(), type, 1, null).getResponse().getStatus()).isEqualTo(429);
        Thread.sleep(WINDOW_MS + 1_000);
        assertThat(reserve(ip, email(), type, 1, null).getResponse().getStatus()).as("after the window the gate reopens").isEqualTo(201);
    }

    @Test
    void R04_10_anAccountCapRefusalIsDistinguishableFromARateLimitRefusal() throws Exception {
        UUID type = bigType(200);
        String owner = email();
        String ip = "10.20.0.5";
        assertThat(reserve(ip, owner, type, 10, null).getResponse().getStatus()).isEqualTo(201); // exactly the cap, 1 request used
        MvcResult cap = reserve(ip, owner, type, 1, null);                                         // request 2: inside the rate limit
        assertThat(cap.getResponse().getStatus()).isEqualTo(429);
        assertThat(cap.getResponse().getHeader("Retry-After")).as("cap 429 is not a rate-limit 429").isNull();
        JsonNode body = json.readTree(cap.getResponse().getContentAsString());
        assertThat(body.get("message").asText()).doesNotContain("Too many requests");
        assertThat(reserved(type)).isEqualTo(10);
    }
}
