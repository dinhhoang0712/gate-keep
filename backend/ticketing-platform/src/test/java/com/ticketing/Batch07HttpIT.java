package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * BATCH-07 HTTP-level behaviour over the real Spring Security chain, controllers, open-in-view and the real connection pool
 * (Testcontainers PostgreSQL; no Development database or broker).
 */
@AutoConfigureMockMvc
class Batch07HttpIT extends AdmissionITSupport {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void authority() {
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> {
            Jwt jwt = i.getArgument(0);
            return new CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    static RequestPostProcessor as(String email, String role) {
        return jwt().jwt(j -> j.subject(email).claim("email", email).claim("roles", List.of(role))).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private MvcResult scanHttp(String key, String qr, UUID idempotencyKey, Instant at) throws Exception {
        return mvc.perform(post("/api/checkin").contentType(MediaType.APPLICATION_JSON).header("X-Device-Key", key)
                .content(json.writeValueAsString(Map.of("qrPayload", qr, "idempotencyKey", idempotencyKey.toString(), "clientCheckinAt", at.toString())))).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ------------------------------------------------------------------------------------------ pool starvation (live defect)

    @Test
    void concurrentHttpScansNeverStarveTheConnectionPool() throws Exception {
        // Found live by the Virtual Scanner Lab: with open-in-view pinning one connection per request, any JDBC call that needs a
        // second connection deadlocks the pool once concurrent scans reach its size (Hikari default 10). 24 > 10 reproduces it.
        Ticket t = freshTicket(2);
        int n = 24;
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < n; i++) keys.add(globalKey());
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<MvcResult>> futures = new ArrayList<>();
        for (String k : keys) {
            futures.add(pool.submit(() -> {
                go.await();
                return scanHttp(k, t.getQrPayload(), UUID.randomUUID(), Instant.now());
            }));
        }
        go.countDown();
        int accepted = 0, duplicate = 0;
        for (Future<MvcResult> f : futures) {
            MvcResult r = f.get(60, TimeUnit.SECONDS);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            String outcome = body(r).get("outcome").asText();
            if (outcome.equals("ACCEPTED")) accepted++;
            else if (outcome.equals("DUPLICATE")) duplicate++;
        }
        pool.shutdownNow();
        assertThat(accepted).isEqualTo(2);
        assertThat(duplicate).isEqualTo(n - 2);
        assertThat(accepted(t.getTicketId())).isEqualTo(2);
    }

    // ------------------------------------------------------------------------------------------ protocol over HTTP

    @Test
    void replayIsIdempotentAndIdentifierReuseIsA409WithoutDisclosure() throws Exception {
        Ticket t = freshTicket(1);
        String a = globalKey(), b = globalKey();
        UUID k = UUID.randomUUID();
        Instant at = Instant.now();
        MvcResult first = scanHttp(a, t.getQrPayload(), k, at), again = scanHttp(a, t.getQrPayload(), k, at);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(first).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(again).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(body(again).get("entryNo").asInt()).isEqualTo(1);
        MvcResult other = scanHttp(b, t.getQrPayload(), k, at);
        assertThat(other.getResponse().getStatus()).isEqualTo(409);
        assertThat(other.getResponse().getContentAsString()).contains("CHECKIN_REQUEST_CONFLICT").doesNotContain(t.getTicketId().toString()).doesNotContain("ACCEPTED");
        assertThat(scanHttp(a, freshTicket(1).getQrPayload(), k, at).getResponse().getStatus()).isEqualTo(409);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    @Test
    void unknownOrRevokedKeysAreRejectedWithAStructuredOutcomeAndNeverAdmit() throws Exception {
        Ticket t = freshTicket(1);
        MvcResult junk = scanHttp("junk-key", t.getQrPayload(), UUID.randomUUID(), Instant.now());
        assertThat(junk.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(junk).get("outcome").asText()).isEqualTo("DEVICE_NOT_FOUND");
        RegisteredDevice d = device(null);
        mvc.perform(patch("/api/checkin/devices/" + d.device().getDeviceId() + "/revoke").with(as("admin@example.com", "ADMIN"))).andReturn();
        MvcResult revoked = scanHttp(d.plaintextApiKey(), t.getQrPayload(), UUID.randomUUID(), Instant.now());
        assertThat(body(revoked).get("outcome").asText()).isEqualTo("DEVICE_REVOKED");
        assertThat(accepted(t.getTicketId())).isZero();
    }

    @Test
    void batchReportsPerItemErrorsInsteadOfFailingTheWholeRequest() throws Exception {
        String key = globalKey();
        Ticket a = freshTicket(1), b = freshTicket(1);
        UUID reused = UUID.randomUUID();
        Instant at = Instant.now();
        scanHttp(key, a.getQrPayload(), reused, at);
        List<Map<String, String>> items = List.of(
                Map.of("qrPayload", b.getQrPayload(), "idempotencyKey", UUID.randomUUID().toString(), "clientCheckinAt", at.toString()),
                Map.of("qrPayload", b.getQrPayload(), "idempotencyKey", reused.toString(), "clientCheckinAt", at.toString()),
                Map.of("qrPayload", "garbage", "idempotencyKey", UUID.randomUUID().toString(), "clientCheckinAt", at.toString()));
        MvcResult r = mvc.perform(post("/api/checkin/batch").contentType(MediaType.APPLICATION_JSON).header("X-Device-Key", key).content(json.writeValueAsString(items))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode rows = body(r);
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(rows.get(1).get("error").asText()).isEqualTo("CHECKIN_REQUEST_CONFLICT");
        assertThat(rows.get(1).get("ticketId").isNull()).isTrue();
        assertThat(rows.get(2).get("outcome").asText()).isEqualTo("INVALID_SIGNATURE");
    }

    // ------------------------------------------------------------------------------------------ device session + history

    @Test
    void deviceSessionAuthenticatesWithoutEchoingTheKey() throws Exception {
        UUID eventId = newEvent();
        RegisteredDevice d = device(eventId);
        MvcResult ok = mvc.perform(get("/api/checkin/device/session").header("X-Device-Key", d.plaintextApiKey())).andReturn();
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(ok).get("eventId").asText()).isEqualTo(eventId.toString());
        assertThat(ok.getResponse().getContentAsString()).doesNotContain(d.plaintextApiKey()).doesNotContain("apiKey");
        for (String bad : new String[]{"nope", ""}) {
            MvcResult r = mvc.perform(get("/api/checkin/device/session").header("X-Device-Key", bad)).andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(401);
            assertThat(body(r).get("code").asText()).isEqualTo("DEVICE_NOT_AUTHORIZED");
        }
        assertThat(mvc.perform(get("/api/checkin/device/session")).andReturn().getResponse().getStatus()).isEqualTo(401);
        mvc.perform(patch("/api/checkin/devices/" + d.device().getDeviceId() + "/revoke").with(as("admin@example.com", "ADMIN"))).andReturn();
        assertThat(mvc.perform(get("/api/checkin/device/session").header("X-Device-Key", d.plaintextApiKey())).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/api/checkin/device/records").header("X-Device-Key", d.plaintextApiKey())).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void admissionHistoryIsAuthorizedPagedAndFreeOfPayloadsAndPii() throws Exception {
        UUID eventId = newEvent();
        UUID type = newType(eventId, 1).getTicketTypeId();
        RegisteredDevice d = device(eventId);
        Ticket t1 = ticket(eventId, type);
        scan(d.plaintextApiKey(), t1.getQrPayload());
        scan(d.plaintextApiKey(), t1.getQrPayload());
        String url = "/api/checkin/events/" + eventId + "/records";
        assertThat(mvc.perform(get(url)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get(url).with(as("buyer@example.com", "USER"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(url).with(as("someone.else@example.com", "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(404);
        MvcResult owner = mvc.perform(get(url).param("size", "1").with(as(ORG, "ORGANIZER"))).andReturn();
        assertThat(owner.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(owner).get("total").asInt()).isEqualTo(2);
        assertThat(body(owner).get("items")).hasSize(1);
        String text = owner.getResponse().getContentAsString();
        assertThat(text).doesNotContain(t1.getQrPayload()).doesNotContain("holder").doesNotContain("@example.com").doesNotContain(d.plaintextApiKey());
        assertThat(body(mvc.perform(get(url).param("outcome", "DUPLICATE").with(as("admin@example.com", "ADMIN"))).andReturn()).get("total").asInt()).isEqualTo(1);
        assertThat(mvc.perform(get(url).param("size", "100000").with(as(ORG, "ORGANIZER"))).andReturn().getResponse().getStatus()).isLessThan(500);
        // the device's own recent attempts
        MvcResult recent = mvc.perform(get("/api/checkin/device/records").header("X-Device-Key", d.plaintextApiKey())).andReturn();
        assertThat(recent.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(recent)).hasSize(2);
    }

    // ------------------------------------------------------------------------------------------ device administration scope

    @Test
    void deviceAdministrationScopeAndLabelValidation() throws Exception {
        UUID mine = newEvent();
        String org = ORG, other = "other.organizer@example.com";
        // organizer: own event only; never a global device
        assertThat(register(as(org, "ORGANIZER"), "Gate", mine)).isEqualTo(201);
        assertThat(register(as(org, "ORGANIZER"), "Global", null)).isEqualTo(403);
        assertThat(register(as(other, "ORGANIZER"), "Not mine", mine)).isEqualTo(404);
        assertThat(register(as("admin@example.com", "ADMIN"), "Unknown event", UUID.randomUUID())).as("OI-B07-03: unknown event id").isEqualTo(404);
        assertThat(register(as("admin@example.com", "ADMIN"), "Global", null)).isEqualTo(201);
        assertThat(register(as("buyer@example.com", "USER"), "Nope", mine)).isEqualTo(403);
        // label validation
        assertThat(register(as(org, "ORGANIZER"), "x".repeat(256), mine)).isEqualTo(400);
        assertThat(register(as(org, "ORGANIZER"), "   ", mine)).isEqualTo(400);
        // listing
        assertThat(mvc.perform(get("/api/checkin/devices").with(as(org, "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/checkin/devices").param("eventId", mine.toString()).with(as(org, "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/checkin/devices").param("eventId", mine.toString()).with(as(other, "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/checkin/devices").with(as("admin@example.com", "ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(200);
        // revocation scope
        RegisteredDevice global = device(null), scoped = device(mine);
        assertThat(mvc.perform(patch("/api/checkin/devices/" + global.device().getDeviceId() + "/revoke").with(as(org, "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(patch("/api/checkin/devices/" + scoped.device().getDeviceId() + "/revoke").with(as(other, "ORGANIZER"))).andReturn().getResponse().getStatus()).isEqualTo(404);
        MvcResult done = mvc.perform(patch("/api/checkin/devices/" + scoped.device().getDeviceId() + "/revoke").with(as(org, "ORGANIZER"))).andReturn();
        assertThat(done.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(done).get("status").asText()).isEqualTo("REVOKED");
        assertThat(done.getResponse().getContentAsString()).doesNotContain(scoped.plaintextApiKey());
        assertThat(deviceStatus(global.device().getDeviceId())).isEqualTo("ACTIVE");
    }


    @Test
    void deviceListNeverExposesKeysAndShowsAGlobalDeviceWithANullEvent() throws Exception {
        String label = "Global list check " + UUID.randomUUID();
        MvcResult created = mvc.perform(post("/api/checkin/devices").with(as("admin@example.com", "ADMIN")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("label", label)))).andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String rawKey = body(created).get("apiKey").asText();
        assertThat(rawKey).as("the raw key is returned once, on registration").isNotBlank();
        MvcResult list = mvc.perform(get("/api/checkin/devices").with(as("admin@example.com", "ADMIN"))).andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        String text = list.getResponse().getContentAsString();
        assertThat(text).doesNotContain(rawKey).doesNotContainIgnoringCase("apiKey").doesNotContainIgnoringCase("api_key_hash");
        JsonNode row = null;
        for (JsonNode n : json.readTree(text)) {
            if (label.equals(n.path("label").asText())) row = n;
        }
        assertThat(row).as("the new global device is listed").isNotNull();
        assertThat(row.path("eventId").isNull() || row.path("eventId").isMissingNode()).as("global device has no event").isTrue();
    }

    // ------------------------------------------------------------------------------------------ input limits (F7-11)

    @Test
    void inputLimitsAreEnforcedWith400() throws Exception {
        String key = globalKey();
        Instant at = Instant.now();
        assertThat(scanHttp(key, "x".repeat(4097), UUID.randomUUID(), at).getResponse().getStatus()).isEqualTo(400);
        assertThat(scanHttp(key, "", UUID.randomUUID(), at).getResponse().getStatus()).isEqualTo(400);
        assertThat(scanHttp(key, "x".repeat(4096), UUID.randomUUID(), at).getResponse().getStatus()).isEqualTo(200); // at the bound: structured rejection
        MvcResult bad = mvc.perform(post("/api/checkin").contentType(MediaType.APPLICATION_JSON).header("X-Device-Key", key)
                .content("{\"qrPayload\":\"a.b.c\",\"idempotencyKey\":\"not-a-uuid\",\"clientCheckinAt\":\"" + at + "\"}")).andReturn();
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(post("/api/checkin").contentType(MediaType.APPLICATION_JSON).header("X-Device-Key", key).content("{not json")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    private int register(RequestPostProcessor who, String label, UUID eventId) throws Exception {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("label", label);
        m.put("eventId", eventId == null ? null : eventId.toString());
        return mvc.perform(post("/api/checkin/devices").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m)).with(who)).andReturn().getResponse().getStatus();
    }
}
