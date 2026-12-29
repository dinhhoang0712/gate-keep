package com.ticketing.audit.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.ingest.IngestFixtures;
import com.ticketing.audit.ingest.IngestionProcessor;
import com.ticketing.audit.persistence.AuditPostgresSupportAccess;
import com.ticketing.audit.reconcile.FakeSource;
import com.ticketing.audit.reconcile.ReconciliationRepository;
import com.ticketing.audit.reconcile.SourceClient;
import com.ticketing.audit.security.AuthorityResolver;
import com.ticketing.audit.security.CurrentAuthority;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * WP12-08 on real PostgreSQL as the least-privileged runtime role, through the real security filter chain. Only Identity is replaced by a controllable
 * resolver (so legacy/uid tokens, revoked and changed authority can be driven); the live Identity path is exercised by the cross-service E2E.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class AuditQueryApiIT {
    // WP12-11: executed (action|outcome) observations of this class, written once at the end; the coverage matrix is built from this file, not from names in sources
    private static final java.util.Set<String> OBSERVED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @AfterEach
    void observeAuditPairs() {
        OBSERVED.addAll(jdbc.queryForList("SELECT DISTINCT action || '|' || outcome FROM audit_events WHERE source_service = 'audit-service'", String.class));
    }

    @AfterAll
    static void writeObservedAuditPairs() throws java.io.IOException {
        java.nio.file.Files.writeString(java.nio.file.Path.of("target", "audit-coverage-observed.txt"), String.join("\n", new java.util.TreeSet<>(OBSERVED)) + "\n");
    }

    static final AtomicReference<Supplier<CurrentAuthority>> authority = new AtomicReference<>();
    static final AtomicReference<RuntimeException> authorityFailure = new AtomicReference<>();
    static final FakeSource idSource = new FakeSource();
    static final AtomicLong seq = new AtomicLong(2_000_000);
    static final UUID ADMIN_ID = UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001");
    static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        AuthorityResolver fakeAuthority() {
            return token -> {
                if (authorityFailure.get() != null) {
                    throw authorityFailure.get();
                }
                return authority.get().get();
            };
        }

        @Bean
        @Primary
        com.ticketing.audit.reconcile.SourceClients testSourceClients() {
            return new com.ticketing.audit.reconcile.SourceClients(Map.of("identity-service", idSource));
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupportAccess.register(r);
        r.add("audit.query.export-max-rows", () -> "20");
        r.add("audit.reconcile.enabled", () -> "true");
        r.add("audit.reconcile.sources.identity-service.base-url", () -> "http://127.0.0.1:1");
        r.add("audit.reconcile.sources.identity-service.credential", () -> "x".repeat(40));
        r.add("audit.reconcile.sources.ticketing-platform.base-url", () -> "http://127.0.0.1:1");
        r.add("audit.reconcile.sources.ticketing-platform.credential", () -> "y".repeat(40));
        r.add("audit.reconcile.interval", () -> "P30D"); // the scheduler never fires during the test
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired IngestionProcessor processor;
    @Autowired ReconciliationRepository reconRepo;
    @Autowired com.ticketing.audit.persistence.LeaseRepository leases;

    @BeforeEach
    void admin() {
        authorityFailure.set(null);
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("ADMIN"), true, ADMIN_ID));
    }

    // ------------------------------------------------------------------ helpers

    private static RequestPostProcessor token(String... roleClaims) {
        return jwt().jwt(j -> j.subject("admin@example.test").claim("roles", List.of(roleClaims)));
    }

    private static RequestPostProcessor tokenWithUid(UUID uid) {
        return jwt().jwt(j -> j.subject("admin@example.test").claim("roles", List.of("ADMIN")).claim("uid", uid.toString()));
    }

    private MvcResult call(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b.with(token("ADMIN"))).andReturn();
    }

    private JsonNode ok(MockHttpServletRequestBuilder b) throws Exception {
        MvcResult r = call(b);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return JSON.readTree(r.getResponse().getContentAsString());
    }

    private String code(MockHttpServletRequestBuilder b, int status) throws Exception {
        MvcResult r = call(b);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return JSON.readTree(r.getResponse().getContentAsString()).path("code").asText();
    }

    private String tag() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private UUID store(String fixture, String source, String correlation, Instant at, Consumer<Map<String, Object>> tweak) throws Exception {
        UUID id = UUID.randomUUID();
        String when = at.toString().length() == 20 ? at.toString().replace("Z", ".000Z") : at.toString();
        String env = IngestFixtures.build(fixture, id, seq.incrementAndGet(), m -> {
            m.put("correlationId", correlation);
            m.put("occurredAt", when);
            if (tweak != null) {
                tweak.accept(m);
            }
        });
        String topic = source.equals("identity-service") ? "audit.events.identity.v1" : "audit.events.ticketing.v1";
        assertThat(processor.process(topic, 0, seq.get(), null, env)).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        return id;
    }

    @SuppressWarnings("unchecked")
    private static void resourceId(Map<String, Object> m, String id) {
        ((Map<String, Object>) m.get("resource")).put("id", id);
    }

    private long selfEvents(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE source_service = 'audit-service' AND action = ?", Long.class, action);
    }

    private List<String> ids(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("items").forEach(i -> out.add(i.get("eventId").asText()));
        return out;
    }

    // ------------------------------------------------------------------ authorization

    @Test
    void onlyAnActiveAdminAsSeenByIdentityNowIsServedAndTheTokenRolesClaimIsNeverTrusted() throws Exception {
        String url = "/api/admin/audit/events?from=2030-01-01T00:00:00Z&to=2030-01-02T00:00:00Z";
        assertThat(mvc.perform(get(url)).andReturn().getResponse().getStatus()).as("no token").isEqualTo(401);
        assertThat(mvc.perform(get("/api/admin/audit/export")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus()).isEqualTo(401);

        for (String role : List.of("USER", "ORGANIZER")) {
            authority.set(() -> new CurrentAuthority("ACTIVE", List.of(role), true, ADMIN_ID));
            MvcResult r = mvc.perform(get(url).with(token("ADMIN"))).andReturn(); // the stale token claims ADMIN
            assertThat(r.getResponse().getStatus()).as(role).isEqualTo(403);
            assertThat(JSON.readTree(r.getResponse().getContentAsString()).get("code").asText()).isEqualTo("ADMIN_REQUIRED");
        }
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("ADMIN"), true, ADMIN_ID));
        assertThat(mvc.perform(get(url).with(token())).andReturn().getResponse().getStatus()).as("token without a roles claim").isEqualTo(200);
        authority.set(() -> new CurrentAuthority("LOCKED", List.of("ADMIN"), true, ADMIN_ID));
        assertThat(mvc.perform(get(url).with(token("ADMIN"))).andReturn().getResponse().getStatus()).as("locked account").isEqualTo(403);
        authorityFailure.set(new AuthorityResolver.Denied());
        assertThat(mvc.perform(get(url).with(token("ADMIN"))).andReturn().getResponse().getStatus()).as("identity denies the token").isEqualTo(403);
        authorityFailure.set(new AuthorityResolver.Unavailable(null));
        MvcResult down = mvc.perform(get(url).with(token("ADMIN"))).andReturn();
        assertThat(down.getResponse().getStatus()).as("fail closed").isEqualTo(503);
        assertThat(down.getResponse().getContentAsString()).doesNotContain("items");
    }

    @Test
    void refusedCallersOnSensitiveRoutesAreRecordedAsDeniedWithTheServerResolvedIdentity() throws Exception {
        UUID userId = UUID.randomUUID();
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("USER"), true, userId));
        long reads = selfEvents("AUDIT_SENSITIVE_READ");
        long exports = selfEvents("AUDIT_EXPORT_CREATED");
        long replays = selfEvents("AUDIT_REPLAY_REQUESTED");
        assertThat(mvc.perform(get("/api/admin/audit/events/" + UUID.randomUUID()).with(token("ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/admin/audit/export").with(token("ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[]}")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/admin/audit/correlations/abc").with(token("ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).isEqualTo(reads + 2);
        assertThat(selfEvents("AUDIT_EXPORT_CREATED")).isEqualTo(exports + 1);
        assertThat(selfEvents("AUDIT_REPLAY_REQUESTED")).isEqualTo(replays + 1);
        var denied = jdbc.queryForList("SELECT outcome, reason_code, actor_type, actor_roles::text AS roles FROM audit_events WHERE source_service='audit-service' AND actor_id = ?", userId.toString());
        assertThat(denied).hasSize(4).allSatisfy(r -> {
            assertThat(r.get("outcome")).isEqualTo("DENIED");
            assertThat(r.get("reason_code")).isEqualTo("NOT_ADMIN");
            assertThat(r.get("actor_type")).isEqualTo("USER");
            assertThat(r.get("roles").toString()).contains("USER").doesNotContain("ADMIN");
        });
        long before = selfEvents("AUDIT_SENSITIVE_READ");
        mvc.perform(get("/api/admin/audit/events?from=2030-01-01T00:00:00Z&to=2030-01-02T00:00:00Z").with(token("ADMIN")));
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).as("a plain list search is not a self-audited route").isEqualTo(before);
    }

    // ------------------------------------------------------------------ pagination and filters

    @Test
    void keysetPaginationIsStableWithTiesAndConcurrentInsertsAndNeverSkipsOrRepeats() throws Exception {
        String t = tag();
        Instant same = Instant.parse("2031-03-03T03:03:03Z");
        Set<String> expected = new LinkedHashSet<>();
        for (int i = 0; i < 17; i++) {
            expected.add(store("role-changed.json", "identity-service", t, i < 9 ? same : same.plusSeconds(i), null).toString()); // 9 rows share one timestamp
        }
        String base = "/api/admin/audit/events?correlationId=" + t + "&limit=4";
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        UUID late = null;
        do {
            JsonNode page = ok(get(base + (cursor == null ? "" : "&cursor=" + cursor)));
            assertThat(page.get("items").size()).isLessThanOrEqualTo(4);
            seen.addAll(ids(page));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asText();
            if (pages++ == 1) { // a NEWER event arrives mid-walk: it sorts before everything already served, so it must not shift the remaining pages
                late = store("role-changed.json", "identity-service", t, Instant.parse("2032-01-01T00:00:00Z"), null);
            }
        } while (cursor != null);
        assertThat(seen).as("no repeats").doesNotHaveDuplicates();
        assertThat(seen).as("every pre-existing event exactly once").containsExactlyInAnyOrderElementsOf(expected);
        assertThat(seen).doesNotContain(late.toString());
        JsonNode all = ok(get("/api/admin/audit/events?correlationId=" + t + "&limit=200"));
        assertThat(all.get("items").size()).isEqualTo(18);
        for (int i = 1; i < all.get("items").size(); i++) {
            JsonNode a = all.get("items").get(i - 1);
            JsonNode b = all.get("items").get(i);
            String ka = a.get("occurredAt").asText() + "|" + a.get("eventId").asText();
            String kb = b.get("occurredAt").asText() + "|" + b.get("eventId").asText();
            assertThat(ka.compareTo(kb)).as("strict (occurredAt, eventId) descending order").isGreaterThan(0);
        }
    }

    @Test
    void everyFilterNarrowsToExactlyTheMatchingEventsAndTheResponseNeverCarriesPayloads() throws Exception {
        String t = tag();
        Instant at = Instant.parse("2033-05-05T10:00:00Z");
        UUID scope = UUID.randomUUID();
        UUID idn = store("role-changed.json", "identity-service", t, at, m -> resourceId(m, "res-" + t));
        UUID tkt = store("device-revoked.json", "ticketing-platform", t, at.plusSeconds(60), m -> ((Map<String, Object>) m.get("scope")).put("eventId", scope.toString()));
        UUID rejected = store("admission-unauthenticated-rejected.json", "ticketing-platform", t, at.plusSeconds(120), null);
        String b = "/api/admin/audit/events?correlationId=" + t;
        assertThat(ids(ok(get(b)))).containsExactlyInAnyOrder(idn.toString(), tkt.toString(), rejected.toString());
        assertThat(ids(ok(get(b + "&sourceService=identity-service")))).containsExactly(idn.toString());
        assertThat(ids(ok(get(b + "&sourceService=ticketing-platform")))).containsExactlyInAnyOrder(tkt.toString(), rejected.toString());
        assertThat(ids(ok(get(b + "&action=ROLE_CHANGED")))).containsExactly(idn.toString());
        assertThat(ids(ok(get(b + "&scopeEventId=" + scope)))).containsExactly(tkt.toString());
        String rejectedOutcome = jdbc.queryForObject("SELECT outcome FROM audit_events WHERE event_id = ?", String.class, rejected);
        assertThat(ids(ok(get(b + "&outcome=" + rejectedOutcome)))).contains(rejected.toString());
        assertThat(ids(ok(get(b + "&outcome=FAILURE")))).as("no FAILURE among these").doesNotContain(idn.toString());
        assertThat(ids(ok(get(b + "&domain=IDENTITY")))).containsExactly(idn.toString());
        assertThat(ids(ok(get(b + "&resourceType=USER&resourceId=res-" + t)))).containsExactly(idn.toString());
        String actorId = jdbc.queryForObject("SELECT actor_id FROM audit_events WHERE event_id = ?", String.class, idn);
        assertThat(ids(ok(get(b + "&actorId=" + actorId)))).contains(idn.toString());
        assertThat(ids(ok(get(b + "&from=2033-05-05T10:00:30Z&to=2033-05-05T10:01:30Z")))).containsExactly(tkt.toString());
        assertThat(ids(ok(get(b + "&from=2033-05-05T10:00:00Z&to=2033-05-05T10:00:01Z")))).as("[from, to)").containsExactly(idn.toString());
        assertThat(ids(ok(get("/api/admin/audit/resources/USER/res-" + t + "/timeline")))).containsExactly(idn.toString());
        assertThat(ids(ok(get("/api/admin/audit/actors/" + actorId + "/timeline?limit=200")))).contains(idn.toString());
        JsonNode item = ok(get(b)).get("items").get(0);
        assertThat(item.has("before") || item.has("after") || item.has("metadata")).isFalse();
        assertThat(item.toString()).doesNotContainIgnoringCase("password").doesNotContainIgnoringCase("token").doesNotContain("kafka");
        JsonNode asOf = ok(get(b)).get("asOf");
        assertThat(asOf.get("completeness").asText()).as("freshness is information, never a completeness claim").isEqualTo("NOT_ASSERTED");
        assertThat(asOf.get("sources").size()).isEqualTo(3);
    }

    @Test
    void invalidRequestsAreRejectedWithClosedCodesAndNeverEchoTheirValues() throws Exception {
        String w = "from=2030-01-01T00:00:00Z&to=2030-01-05T00:00:00Z";
        String evil = "%27%3Cscript%3E%3B%20DROP%20TABLE%20x";
        for (String bad : List.of(w + "&limit=0", w + "&limit=201", w + "&limit=abc", w + "&limit=-5", w + "&cursor=not-a-cursor", w + "&cursor=" + "A".repeat(500),
                w + "&domain=" + evil, w + "&outcome=MAYBE", w + "&sourceService=other", w + "&action=lower", w + "&actorId=" + evil, w + "&resourceId=onlyid",
                w + "&unknown=1", w + "&scopeEventId=nope", "from=2030-01-05T00:00:00Z&to=2030-01-01T00:00:00Z", "from=yesterday&to=today")) {
            MvcResult r = call(get("/api/admin/audit/events?" + bad));
            assertThat(r.getResponse().getStatus()).as(bad).isEqualTo(400);
            assertThat(r.getResponse().getContentAsString()).as("no echo").doesNotContain("script").doesNotContain("DROP").doesNotContain("not-a-cursor").doesNotContain("yesterday");
        }
        assertThat(code(get("/api/admin/audit/events"), 400)).isEqualTo("RANGE_REQUIRED");
        assertThat(code(get("/api/admin/audit/events?from=2030-01-01T00:00:00Z&to=2030-03-01T00:00:00Z"), 400)).as("> 31 days unanchored").isEqualTo("RANGE_REQUIRED");
        assertThat(call(get("/api/admin/audit/events?from=2030-01-01T00:00:00Z&to=2030-03-01T00:00:00Z&correlationId=abc")).getResponse().getStatus()).as("anchored: allowed").isEqualTo(200);
        assertThat(code(get("/api/admin/audit/events/not-a-uuid"), 400)).isEqualTo("INVALID_ID");
        assertThat(code(get("/api/admin/audit/events/" + UUID.randomUUID()), 404)).isEqualTo("EVENT_NOT_FOUND");
        assertThat(code(get("/api/admin/audit/export?" + w + "&format=xml"), 400)).isEqualTo("INVALID_FORMAT");
        assertThat(code(get("/api/admin/audit/export?" + w + "&limit=5"), 400)).isEqualTo("INVALID_FILTER");
        assertThat(code(get("/api/admin/audit/reconciliation/items?kind=BOGUS"), 400)).isEqualTo("INVALID_FILTER");
        assertThat(code(get("/api/admin/audit/reconciliation/runs?status=BOGUS"), 400)).isEqualTo("INVALID_FILTER");
        assertThat(mvc.perform(post("/api/admin/audit/events").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus()).isIn(404, 405);
        assertThat(mvc.perform(delete("/api/admin/audit/events/" + UUID.randomUUID()).with(token("ADMIN"))).andReturn().getResponse().getStatus()).isIn(404, 405);
    }

    // ------------------------------------------------------------------ self-audit, legacy/uid tokens

    @Test
    void detailAndCorrelationAreRecordedBeforeTheDataLeavesAndActorsComeFromIdentityForLegacyAndUidTokens() throws Exception {
        String t = tag();
        UUID ev = store("role-changed.json", "identity-service", t, Instant.parse("2034-01-01T00:00:00Z"), null);
        long reads = selfEvents("AUDIT_SENSITIVE_READ");
        JsonNode d = JSON.readTree(mvc.perform(get("/api/admin/audit/events/" + ev).with(token("ADMIN"))).andReturn().getResponse().getContentAsString()); // legacy token: no uid claim
        assertThat(d.get("eventId").asText()).isEqualTo(ev.toString());
        assertThat(d.has("before")).isTrue();
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).isEqualTo(reads + 1);
        UUID forged = UUID.randomUUID();
        mvc.perform(get("/api/admin/audit/events/" + ev).with(tokenWithUid(forged))).andReturn(); // a uid claim that disagrees with Identity
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).isEqualTo(reads + 2);
        var rows = jdbc.queryForList("SELECT actor_id, actor_type, outcome, resource_type, domain FROM audit_events WHERE source_service='audit-service' AND action='AUDIT_SENSITIVE_READ' AND resource_id = ?", ev.toString());
        assertThat(rows).hasSize(2).allSatisfy(r -> {
            assertThat(r.get("actor_id")).isEqualTo(ADMIN_ID.toString());
            assertThat(r.get("actor_id")).isNotEqualTo(forged.toString());
            assertThat(r.get("outcome")).isEqualTo("SUCCESS");
            assertThat(r.get("resource_type")).isEqualTo("AUDIT_QUERY");
            assertThat(r.get("domain")).isEqualTo("AUDIT");
        });
        long before = selfEvents("AUDIT_SENSITIVE_READ");
        JsonNode corr = JSON.readTree(mvc.perform(get("/api/admin/audit/correlations/" + t).with(token("ADMIN"))).andReturn().getResponse().getContentAsString());
        assertThat(ids(corr)).containsExactly(ev.toString());
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).isEqualTo(before + 1);
        ok(get("/api/admin/audit/events?correlationId=" + t));
        ok(get("/api/admin/audit/reconciliation/status"));
        ok(get("/api/admin/audit/reconciliation/runs"));
        ok(get("/api/admin/audit/ingestion-failures"));
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).as("list searches and operational views are not sensitive reads").isEqualTo(before + 1);
        String selfId = jdbc.queryForObject("SELECT event_id::text FROM audit_events WHERE source_service='audit-service' ORDER BY ingested_at DESC LIMIT 1", String.class);
        long b2 = selfEvents("AUDIT_SENSITIVE_READ");
        call(get("/api/admin/audit/events/" + selfId));
        assertThat(selfEvents("AUDIT_SENSITIVE_READ")).as("reading a self event is one non-recursive sensitive read").isEqualTo(b2 + 1);
    }

    @Test
    void ifTheAccessCannotBeRecordedTheSensitiveReadExportAndReplayAreRefusedAndReturnNothing() throws Exception {
        String t = tag();
        UUID ev = store("role-changed.json", "identity-service", t, Instant.parse("2034-02-02T00:00:00Z"), null);
        ok(get("/api/admin/audit/events/" + ev)); // make sure the sequence has been used at least once
        try (Connection owner = AuditPostgresSupportAccess.as("audit_migrator", AuditPostgresSupportAccess.migratorPassword()); var st = owner.createStatement()) {
            var rs = st.executeQuery("SELECT last_value FROM audit_self_event_seq"); // the runtime role (USAGE only) cannot read it, the owner can
            rs.next();
            long current = rs.getLong(1);
            st.execute("ALTER SEQUENCE audit_self_event_seq MINVALUE 0 MAXVALUE " + current + " NO CYCLE"); // exhausted: every further self event fails
        }
        try {
            MvcResult detail = call(get("/api/admin/audit/events/" + ev));
            assertThat(detail.getResponse().getStatus()).isEqualTo(503);
            assertThat(detail.getResponse().getContentAsString()).doesNotContain(ev.toString()).doesNotContain("before");
            MvcResult export = call(get("/api/admin/audit/export?correlationId=" + t));
            assertThat(export.getResponse().getStatus()).isEqualTo(503);
            assertThat(export.getResponse().getContentAsString()).doesNotContain(ev.toString());
            assertThat(export.getResponse().getHeader("X-Audit-Export-Sha256")).isNull();
            MvcResult corr = call(get("/api/admin/audit/correlations/" + t));
            assertThat(corr.getResponse().getStatus()).isEqualTo(503);
            assertThat(corr.getResponse().getContentAsString()).doesNotContain(ev.toString());
            long events = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);
            MvcResult rep = mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[\"" + UUID.randomUUID() + "\"]}")).andReturn();
            assertThat(rep.getResponse().getStatus()).isEqualTo(503);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).isEqualTo(events);
        } finally {
            try (Connection owner = AuditPostgresSupportAccess.as("audit_migrator", AuditPostgresSupportAccess.migratorPassword()); var st = owner.createStatement()) {
                st.execute("ALTER SEQUENCE audit_self_event_seq NO MAXVALUE");
            }
        }
        assertThat(call(get("/api/admin/audit/events/" + ev)).getResponse().getStatus()).as("recovers once recording works").isEqualTo(200);
    }

    // ------------------------------------------------------------------ export

    @Test
    void exportIsBoundedCountedHashedRecordedAndFormulaSafe() throws Exception {
        String t = tag();
        Instant at = Instant.parse("2035-06-06T06:06:06Z");
        for (int i = 0; i < 5; i++) {
            final int n = i;
            store("role-changed.json", "identity-service", t, at.plusSeconds(i), m -> resourceId(m, n == 0 ? "=HYPERLINK(\"http://evil\",\"x\")" : "r" + n));
        }
        long exports = selfEvents("AUDIT_EXPORT_CREATED");
        MvcResult r = mvc.perform(get("/api/admin/audit/export?correlationId=" + t).with(token("ADMIN"))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        byte[] body = r.getResponse().getContentAsByteArray();
        String text = new String(body, StandardCharsets.UTF_8);
        assertThat(r.getResponse().getHeader("X-Audit-Export-Count")).isEqualTo("5");
        assertThat(r.getResponse().getHeader("X-Audit-Export-Sha256")).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)));
        assertThat(r.getResponse().getContentType()).startsWith("text/csv");
        assertThat(r.getResponse().getHeader("Content-Disposition")).startsWith("attachment");
        assertThat(r.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(text.split("\r\n")).hasSize(6);
        assertThat(text).doesNotContain("\"=HYPERLINK").contains("\"'=HYPERLINK(");
        assertThat(text.toLowerCase()).doesNotContain("before").doesNotContain("metadata").doesNotContain("password");
        assertThat(selfEvents("AUDIT_EXPORT_CREATED")).isEqualTo(exports + 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action='AUDIT_EXPORT_CREATED' AND resource_id = ? AND outcome = 'SUCCESS'", Long.class, r.getResponse().getHeader("X-Audit-Export-Id"))).isEqualTo(1);
        MvcResult nd = mvc.perform(get("/api/admin/audit/export?format=ndjson&correlationId=" + t).with(token("ADMIN"))).andReturn();
        String[] lines = nd.getResponse().getContentAsString().split("\n");
        assertThat(lines).hasSize(5);
        for (String line : lines) {
            assertThat(JSON.readTree(line).get("fingerprint").asText()).hasSize(64);
        }
        String t2 = tag();
        for (int i = 0; i < 21; i++) {
            store("role-changed.json", "identity-service", t2, at.plusSeconds(100 + i), null);
        }
        long before = selfEvents("AUDIT_EXPORT_CREATED");
        MvcResult big = mvc.perform(get("/api/admin/audit/export?correlationId=" + t2).with(token("ADMIN"))).andReturn();
        assertThat(big.getResponse().getStatus()).isEqualTo(422);
        assertThat(JSON.readTree(big.getResponse().getContentAsString()).get("code").asText()).isEqualTo("EXPORT_TOO_LARGE");
        assertThat(selfEvents("AUDIT_EXPORT_CREATED")).as("a refused export is not recorded as created").isEqualTo(before);
        assertThat(code(get("/api/admin/audit/export"), 400)).isEqualTo("RANGE_REQUIRED");
    }

    // ------------------------------------------------------------------ reconciliation views, discrepancy review, replay

    @Test
    void operatorsCanReviewRunsConflictsAndOrphansAndNothingIsChangedByReviewing() throws Exception {
        UUID run = reconRepo.startRun("identity-service", Instant.now());
        UUID conflict = UUID.randomUUID();
        UUID orphan = UUID.randomUUID();
        reconRepo.openItem(run, "identity-service", conflict.toString(), "CONFLICT", "FINGERPRINT_DIFFERS", Instant.now());
        reconRepo.openItem(run, "identity-service", orphan.toString(), "ORPHAN_IN_CENTRAL", "NOT_IN_SOURCE", Instant.now());
        reconRepo.finishRun(run, "COMPLETED", Instant.now(), 10, 8, 2);
        long itemsBefore = jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items", Long.class);
        JsonNode conflicts = ok(get("/api/admin/audit/reconciliation/items?kind=CONFLICT&open=true&limit=200"));
        assertThat(conflicts.get("items").findValuesAsText("eventId")).contains(conflict.toString());
        JsonNode orphans = ok(get("/api/admin/audit/reconciliation/items?kind=ORPHAN_IN_CENTRAL&open=true&sourceService=identity-service&limit=200"));
        assertThat(orphans.get("items").findValuesAsText("eventId")).contains(orphan.toString()).doesNotContain(conflict.toString());
        assertThat(ok(get("/api/admin/audit/reconciliation/items?runId=" + run)).get("items").size()).isEqualTo(2);
        List<String> walked = new ArrayList<>();
        String cursor = null;
        do {
            JsonNode p = ok(get("/api/admin/audit/reconciliation/items?runId=" + run + "&limit=1" + (cursor == null ? "" : "&cursor=" + cursor)));
            p.get("items").forEach(i -> walked.add(i.get("eventId").asText()));
            cursor = p.get("nextCursor").isNull() ? null : p.get("nextCursor").asText();
        } while (cursor != null);
        assertThat(walked).containsExactlyInAnyOrder(conflict.toString(), orphan.toString());
        JsonNode runs = ok(get("/api/admin/audit/reconciliation/runs?sourceService=identity-service&status=COMPLETED&limit=200"));
        assertThat(runs.get("items").findValuesAsText("runId")).contains(run.toString());
        JsonNode status = ok(get("/api/admin/audit/reconciliation/status"));
        assertThat(status.get("asOf").get("completeness").asText()).isEqualTo("NOT_ASSERTED");
        assertThat(status.get("asOf").get("sources").get(0).get("sourceService").asText()).isEqualTo("identity-service");
        assertThat(status.get("asOf").get("sources").get(0).get("openItemsByKind").get("CONFLICT").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items", Long.class)).as("review is read-only").isEqualTo(itemsBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE event_id IN (?, ?) AND closed_at IS NULL", Long.class, conflict, orphan)).isEqualTo(2);
        assertThat(mvc.perform(post("/api/admin/audit/reconciliation/items/1/resolve").with(token("ADMIN"))).andReturn().getResponse().getStatus()).as("no destructive resolution").isIn(404, 405);
    }

    @Test
    void authorizedReplayCopiesOnlyEventsWithAnOpenMissingItemAndNeverTouchesOthers() throws Exception {
        UUID missing = UUID.randomUUID();
        idSource.put(missing.toString(), IngestFixtures.role(missing, seq.incrementAndGet()), "PUBLISHED", Instant.now().minus(Duration.ofHours(2)));
        UUID run = reconRepo.startRun("identity-service", Instant.now());
        reconRepo.openItem(run, "identity-service", missing.toString(), "MISSING_IN_CENTRAL", "PUBLISHED_OLDER_THAN_INGEST_SLA", Instant.now());
        UUID notMissing = UUID.randomUUID();
        reconRepo.openItem(run, "identity-service", notMissing.toString(), "CONFLICT", "FINGERPRINT_DIFFERS", Instant.now());
        UUID unknown = UUID.randomUUID();
        long replays = selfEvents("AUDIT_REPLAY_REQUESTED");

        String body = "{\"eventIds\":[\"" + missing + "\",\"" + notMissing + "\",\"" + unknown + "\"]}";
        MvcResult r = mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode res = JSON.readTree(r.getResponse().getContentAsString()).get("results");
        assertThat(res.get(missing.toString()).asText()).isEqualTo("INSERTED");
        assertThat(res.get(notMissing.toString()).asText()).isEqualTo("NOT_ELIGIBLE");
        assertThat(res.get(unknown.toString()).asText()).isEqualTo("NOT_ELIGIBLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, missing)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id IN (?, ?)", Long.class, notMissing, unknown)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE event_id = ? AND closed_at IS NULL", Long.class, notMissing)).as("conflict stays open").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, missing).trim()).isEqualTo(idSource.rows.get(missing.toString()).fingerprint());
        assertThat(selfEvents("AUDIT_REPLAY_REQUESTED")).isEqualTo(replays + 1);
        MvcResult again = mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(JSON.readTree(again.getResponse().getContentAsString()).get("results").get(missing.toString()).asText()).as("closed item: no longer eligible").isEqualTo("NOT_ELIGIBLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, missing)).isEqualTo(1);
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            many.add("\"" + UUID.randomUUID() + "\"");
        }
        assertThat(mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[" + String.join(",", many) + "]}")).andReturn().getResponse().getStatus()).isEqualTo(422);
        assertThat(mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[\"nope\"]}")).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[]}")).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("not json")).andReturn().getResponse().getStatus()).isEqualTo(400);
        UUID later = UUID.randomUUID();
        idSource.put(later.toString(), IngestFixtures.role(later, seq.incrementAndGet()), "PUBLISHED", Instant.now().minus(Duration.ofHours(2)));
        reconRepo.openItem(run, "identity-service", later.toString(), "MISSING_IN_CENTRAL", "PUBLISHED_OLDER_THAN_INGEST_SLA", Instant.now());
        idSource.failEnvelope = true;
        try {
            MvcResult down = mvc.perform(post("/api/admin/audit/replay").with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[\"" + later + "\"]}")).andReturn();
            assertThat(JSON.readTree(down.getResponse().getContentAsString()).get("results").get(later.toString()).asText()).isEqualTo("SOURCE_UNAVAILABLE");
        } finally {
            idSource.failEnvelope = false;
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_reconciliation_items WHERE event_id = ? AND closed_at IS NULL", Long.class, later)).as("stays open for a later attempt").isEqualTo(1);
    }

    // ------------------------------------------------------------------ database permissions, masking, CSV

    @Test
    void theRuntimeRoleHasExactlyTheNewPrivilegesAndNoWayToAlterAuditData() {
        assertThat(jdbc.queryForObject("SELECT has_sequence_privilege('audit_app', 'audit_self_event_seq', 'USAGE')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT has_sequence_privilege('audit_readonly', 'audit_self_event_seq', 'USAGE')", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE relname = 'audit_self_event_seq'", String.class)).isEqualTo("audit_migrator");
        for (String sql : List.of("UPDATE audit_events SET outcome = 'FAILURE'", "DELETE FROM audit_events", "TRUNCATE audit_events",
                "DROP INDEX idx_audit_events_source_time", "ALTER SEQUENCE audit_self_event_seq RESTART", "UPDATE audit_reconciliation_items SET kind = 'CONFLICT'",
                "DELETE FROM audit_reconciliation_items", "DELETE FROM audit_ingestion_failures")) {
            assertThatThrownBy(() -> jdbc.execute(sql)).as(sql).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE tablename = 'audit_events'", String.class))
                .contains("idx_audit_events_source_time", "idx_audit_events_domain_time", "idx_audit_events_outcome_time");
    }

    // ------------------------------------------------------------------ WP12-09: concurrency, review workflow, bounded self-audit metadata

    private static final String EXPORT_WINDOW = "/api/admin/audit/export?format=csv&from=2031-03-01T00:00:00Z&to=2031-03-02T00:00:00Z";

    private List<Integer> parallel(int n, java.util.concurrent.Callable<Integer> call) throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Integer>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                fs.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<Integer> out = new ArrayList<>();
            for (var f : fs) {
                out.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void onlyOneExportPerAdministratorRunsAtATimeEvenAcrossInstancesAndTheLeaseIsAlwaysReleased() throws Exception {
        var held = leases.tryAcquire("export:" + ADMIN_ID, Duration.ofSeconds(60)).orElseThrow(); // "another instance" is exporting for this administrator
        long before = selfEvents("AUDIT_EXPORT_CREATED");
        try {
            assertThat(code(get(EXPORT_WINDOW), 409)).isEqualTo("EXPORT_ALREADY_RUNNING");
            assertThat(selfEvents("AUDIT_EXPORT_CREATED")).as("a refused export is not recorded as created").isEqualTo(before);
        } finally {
            leases.release(held);
        }
        assertThat(call(get(EXPORT_WINDOW)).getResponse().getStatus()).as("free again once the first ended").isEqualTo(200);
        List<Integer> statuses = parallel(6, () -> call(get(EXPORT_WINDOW)).getResponse().getStatus());
        assertThat(statuses).as("no export fails with a server error under contention").allMatch(c -> c == 200 || c == 409);
        assertThat(statuses).contains(200);
        assertThat(call(get(EXPORT_WINDOW)).getResponse().getStatus()).as("the lease never leaks").isEqualTo(200);
        // another administrator is not blocked by this one
        UUID other = UUID.randomUUID();
        var otherHeld = leases.tryAcquire("export:" + other, Duration.ofSeconds(60)).orElseThrow();
        try {
            assertThat(call(get(EXPORT_WINDOW)).getResponse().getStatus()).isEqualTo(200);
        } finally {
            leases.release(otherHeld);
        }
    }

    @Test
    void onlyOneReplayRunsAtATimeAcrossInstancesAndContendedReplaysNeverFailWithAServerError() throws Exception {
        String body = "{\"eventIds\":[\"" + UUID.randomUUID() + "\"]}";
        var held = leases.tryAcquire("replay", Duration.ofSeconds(60));
        if (held.isEmpty()) {
            jdbc.update("UPDATE audit_leases SET lease_until = clock_timestamp() - interval '1 second' WHERE scope = 'replay'");
            held = leases.tryAcquire("replay", Duration.ofSeconds(60));
        }
        try {
            assertThat(code(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content(body), 409)).isEqualTo("REPLAY_ALREADY_RUNNING");
        } finally {
            leases.release(held.orElseThrow());
        }
        assertThat(call(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content(body)).getResponse().getStatus()).isEqualTo(200);
        List<Integer> statuses = parallel(6, () -> call(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content(body)).getResponse().getStatus());
        assertThat(statuses).allMatch(c -> c == 200 || c == 409);
        assertThat(statuses).contains(200);
        assertThat(call(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content(body)).getResponse().getStatus()).as("the lease never leaks").isEqualTo(200);
    }

    @Test
    void anAdministratorCanInvestigateAndAcknowledgeADiscrepancyWithAJustificationAndNothingOriginalIsChanged() throws Exception {
        UUID run = reconRepo.startRun("identity-service", Instant.now());
        UUID conflict = UUID.randomUUID();
        reconRepo.openItem(run, "identity-service", conflict.toString(), "CONFLICT", "FINGERPRINT_DIFFERS", Instant.now());
        reconRepo.finishRun(run, "COMPLETED", Instant.now(), 1, 0, 1);
        long itemId = jdbc.queryForObject("SELECT item_id FROM audit_reconciliation_items WHERE event_id = ? AND kind = 'CONFLICT'", Long.class, conflict);
        String path = "/api/admin/audit/reconciliation/items/" + itemId + "/reviews";
        Map<String, Object> before = jdbc.queryForMap("SELECT kind, detail, closed_at, opened_at, run_id FROM audit_reconciliation_items WHERE item_id = ?", itemId);
        long eventsBefore = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);

        assertThat(ok(get("/api/admin/audit/reconciliation/items?runId=" + run)).get("items").get(0).get("reviewState").isNull()).isTrue();
        MvcResult created = call(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INVESTIGATING\",\"justification\":\"Comparing the source ledger row with the central row\"}"));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        assertThat(JSON.readTree(created.getResponse().getContentAsString()).get("itemChanged").asBoolean()).isFalse();
        assertThat(call(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\",\"justification\":\"Known: source was rebuilt during the migration window\"}")).getResponse().getStatus()).isEqualTo(201);
        assertThat(ok(get("/api/admin/audit/reconciliation/items?runId=" + run)).get("items").get(0).get("reviewState").asText()).isEqualTo("ACKNOWLEDGED");
        JsonNode reviews = ok(get(path)).get("reviews");
        assertThat(reviews).hasSize(2);
        assertThat(reviews.get(0).get("reviewerUserId").asText()).isEqualTo(ADMIN_ID.toString());
        assertThat(reviews.get(0).get("justification").asText()).contains("rebuilt");

        assertThat(jdbc.queryForMap("SELECT kind, detail, closed_at, opened_at, run_id FROM audit_reconciliation_items WHERE item_id = ?", itemId)).as("review never changes the item").isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).as("no audit event is touched").isEqualTo(eventsBefore);

        assertThat(code(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESOLVED\",\"justification\":\"long enough justification\"}"), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(code(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\",\"justification\":\"short\"}"), 400)).isEqualTo("INVALID_JUSTIFICATION");
        assertThat(code(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\"}"), 400)).isEqualTo("INVALID_JUSTIFICATION");
        assertThat(code(post("/api/admin/audit/reconciliation/items/987654321/reviews").contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\",\"justification\":\"long enough justification\"}"), 404)).isEqualTo("ITEM_NOT_FOUND");
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("USER"), true, ADMIN_ID));
        assertThat(mvc.perform(post(path).with(token("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\",\"justification\":\"long enough justification\"}")).andReturn().getResponse().getStatus()).isEqualTo(403);
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("ADMIN"), true, ADMIN_ID));

        // append-only by privilege AND by trigger: the runtime role cannot rewrite a review
        for (String sql : List.of("UPDATE audit_discrepancy_reviews SET justification = 'edited after the fact'", "DELETE FROM audit_discrepancy_reviews", "TRUNCATE audit_discrepancy_reviews")) {
            assertThatThrownBy(() -> jdbc.execute(sql)).as(sql).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        // only reconciliation closes an item; a closed item can no longer be reviewed
        reconRepo.closeItems("identity-service", conflict.toString(), List.of("CONFLICT"), "TEST_CLOSED", Instant.now());
        assertThat(code(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACKNOWLEDGED\",\"justification\":\"too late, already closed\"}"), 409)).isEqualTo("ITEM_ALREADY_CLOSED");
    }

    @Test
    void sensitiveAccessEventsCarryOnlyBoundedMetadataAndNeverFilterValuesOrIds() throws Exception {
        String t = tag();
        UUID ev = store("role-changed.json", "identity-service", t, Instant.parse("2035-05-05T00:00:00Z"), null);
        ok(get("/api/admin/audit/events/" + ev));
        Map<String, Object> read = jdbc.queryForMap("SELECT metadata::text AS m FROM audit_events WHERE source_service = 'audit-service' AND action = 'AUDIT_SENSITIVE_READ' AND outcome = 'SUCCESS' ORDER BY ingested_at DESC LIMIT 1");
        JsonNode rm = JSON.readTree(read.get("m").toString());
        assertThat(rm.get("target_kind").asText()).isEqualTo("EVENT");
        assertThat(rm.get("result_count").asInt()).isEqualTo(1);
        assertThat(rm.size()).isEqualTo(2);

        ok(get("/api/admin/audit/correlations/" + t));
        JsonNode cm = JSON.readTree(jdbc.queryForObject("SELECT metadata::text FROM audit_events WHERE source_service = 'audit-service' AND action = 'AUDIT_SENSITIVE_READ' ORDER BY ingested_at DESC LIMIT 1", String.class));
        assertThat(cm.get("target_kind").asText()).isEqualTo("CORRELATION");
        assertThat(cm.get("result_count").asInt()).isEqualTo(1);

        MvcResult exp = call(get("/api/admin/audit/export?format=ndjson&correlationId=" + t));
        assertThat(exp.getResponse().getStatus()).isEqualTo(200);
        String em = jdbc.queryForObject("SELECT metadata::text FROM audit_events WHERE source_service = 'audit-service' AND action = 'AUDIT_EXPORT_CREATED' ORDER BY ingested_at DESC LIMIT 1", String.class);
        JsonNode e = JSON.readTree(em);
        assertThat(e.get("format").asText()).isEqualTo("ndjson");
        assertThat(e.get("row_count").asInt()).isEqualTo(1);
        assertThat(e.get("filter_names").asText()).isEqualTo("correlationId");
        assertThat(em).as("the filter VALUE (the correlation id) is never stored").doesNotContain(t);

        call(post("/api/admin/audit/replay").contentType(MediaType.APPLICATION_JSON).content("{\"eventIds\":[\"" + UUID.randomUUID() + "\",\"" + UUID.randomUUID() + "\"]}"));
        JsonNode rp = JSON.readTree(jdbc.queryForObject("SELECT metadata::text FROM audit_events WHERE source_service = 'audit-service' AND action = 'AUDIT_REPLAY_REQUESTED' ORDER BY ingested_at DESC LIMIT 1", String.class));
        assertThat(rp.get("requested_count").asInt()).isEqualTo(2);
        assertThat(rp.size()).isEqualTo(1);
        // a DENIED attempt still carries no metadata (nothing was read)
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("USER"), true, ADMIN_ID));
        mvc.perform(get("/api/admin/audit/events/" + ev).with(token("ADMIN"))).andReturn();
        authority.set(() -> new CurrentAuthority("ACTIVE", List.of("ADMIN"), true, ADMIN_ID));
        assertThat(jdbc.queryForObject("SELECT metadata IS NULL FROM audit_events WHERE source_service = 'audit-service' AND outcome = 'DENIED' ORDER BY ingested_at DESC LIMIT 1", Boolean.class)).isTrue();
    }

    @Test
    void sensitiveLookingKeysAreMaskedInEveryResponseAndCsvCellsCannotStartAFormula() {
        Object masked = AuditQueryRepository.scrub("{\"roles\":\"USER\",\"refreshToken\":\"abc\",\"nested\":{\"Password\":\"p\",\"api_key\":\"k\",\"ok\":1},\"list\":[{\"secret\":\"s\"}]}");
        assertThat(masked.toString()).contains("roles=USER").contains("ok=1").contains("[REDACTED]").doesNotContain("abc").doesNotContain("=p,").doesNotContain("=k,").doesNotContain("=s}");
        assertThat(AuditQueryRepository.scrub(null)).isNull();
        assertThat(AuditQueryRepository.scrub("not json")).isNull();
        for (String f : List.of("=1+1", "+cmd", "-2", "@SUM(A1)", "\tx", "\rx", "|calc")) {
            assertThat(CsvSafety.cell(f)).as(f).startsWith("\"'");
        }
        assertThat(CsvSafety.cell("plain \"quoted\"")).isEqualTo("\"plain \"\"quoted\"\"\"");
        assertThat(CsvSafety.cell(null)).isEqualTo("\"\"");
        assertThat(CsvSafety.cell("a,b\nc")).isEqualTo("\"a,b\nc\"");
    }
}
