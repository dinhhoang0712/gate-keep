package com.ticketing.identity.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WP12-04 end to end inside the Identity application (real Spring context, real security filter chain, real PostgreSQL in an isolated
 * Testcontainer, small connection pool). Kafka is never reached: the audit relay is off, and the outbox publisher has nothing to send.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IdentityAuditIntegrationIT {
    // WP12-11: executed (action|outcome) observations of this class, written once at the end; the coverage matrix is built from this file, not from names in sources
    private static final java.util.Set<String> OBSERVED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @AfterEach
    void observeAuditPairs() {
        OBSERVED.addAll(jdbc.queryForList("SELECT DISTINCT envelope->>'action' || '|' || (envelope->>'outcome') FROM audit_source_event WHERE envelope->>'action' IS NOT NULL AND envelope->>'outcome' IS NOT NULL", String.class));
    }

    @AfterAll
    static void writeObservedAuditPairs() throws java.io.IOException {
        java.nio.file.Files.writeString(java.nio.file.Path.of("target", "audit-coverage-observed.txt"), String.join("\n", new java.util.TreeSet<>(OBSERVED)) + "\n");
    }

    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static final String PASSWORD = "Str0ng!Passw0rd#2026";

    static {
        PG.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        r.add("spring.datasource.url", PG::getJdbcUrl);
        r.add("spring.datasource.username", PG::getUsername);
        r.add("spring.datasource.password", PG::getPassword);
        r.add("spring.datasource.hikari.maximum-pool-size", () -> "3");
        r.add("spring.datasource.hikari.connection-timeout", () -> "5000");
        String keyPath = Files.createTempDirectory("audit-it-keys").resolve("key.pem").toString();
        r.add("security.jwt.private-key-path", () -> keyPath);
        r.add("security.rate-limit.auth-endpoints.max-requests", () -> "100000");
        r.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:1");
        r.add("spring.kafka.producer.properties.max.block.ms", () -> "500");
        r.add("security.internal.authority.shared-secret", () -> "audit-it-secret-with-more-than-32-characters");
        r.add("audit.reconciliation.source.credential", () -> RECON_CREDENTIAL);
    }

    private static final String RECON_CREDENTIAL = "reconciliation-credential-for-tests-0123456789";
    private static final String RECON_HEADER = "X-Audit-Reconciliation-Credential";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired IdentityAuditRecorder recorder;
    @Autowired AuditActorResolver resolver;
    @Autowired com.ticketing.identity.application.service.AdminUserApplicationService adminService;
    @Autowired com.ticketing.identity.application.service.UserApplicationService userService;
    @Autowired com.ticketing.identity.application.service.AccountLockoutRecorder lockoutRecorder;

    @BeforeEach
    void reset() {
        SecurityContextHolder.clearContext();
        jdbc.execute("ALTER TABLE audit_source_event DISABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.execute("DELETE FROM audit_delivery_state");
        jdbc.execute("DELETE FROM audit_source_event");
        jdbc.execute("ALTER TABLE audit_source_event ENABLE TRIGGER trg_audit_source_event_no_update_delete");
        jdbc.execute("DELETE FROM admin_user_audit");
        jdbc.execute("DELETE FROM security_event");
        jdbc.execute("DELETE FROM refresh_tokens");
        jdbc.execute("DELETE FROM user_tokens");
        jdbc.execute("DELETE FROM user_roles");
        jdbc.execute("DELETE FROM users");
    }

    // ------------------------------------------------------------ WP12-07: source manifest and point lookup (real endpoints, real ledger)

    private JsonNode manifest(String after, int limit) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/manifest")
                .param("limit", String.valueOf(limit)).header(RECON_HEADER, RECON_CREDENTIAL);
        if (after != null) {
            req.param("afterEventId", after);
        }
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private List<String> walkManifest(int pageSize) throws Exception {
        List<String> ids = new ArrayList<>();
        String after = null;
        do {
            JsonNode page = manifest(after, pageSize);
            assertThat(page.get("events").size()).isLessThanOrEqualTo(pageSize);
            page.get("events").forEach(e -> ids.add(e.get("eventId").asText()));
            after = page.get("nextAfterEventId").isNull() ? null : page.get("nextAfterEventId").asText();
        } while (after != null);
        return ids;
    }

    @Test
    void sourceManifestRequiresTheDedicatedCredentialAndIsReadOnlyBoundedAndKeysetPaged() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"nobody" + i + "@example.test\",\"password\":\"x\"}"));
        }
        long total = jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class);
        assertThat(total).isGreaterThanOrEqualTo(5);
        var get = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/manifest");
        mvc.perform(get).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/manifest").header(RECON_HEADER, "wrong")).andExpect(status().isUnauthorized());
        // the authority-check secret is a different credential and must not open the audit endpoints
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/manifest").header(RECON_HEADER, "audit-it-secret-with-more-than-32-characters")).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/events/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/manifest").param("limit", "0").header(RECON_HEADER, RECON_CREDENTIAL)).andExpect(status().isBadRequest());
        mvc.perform(post("/internal/audit-source/manifest").header(RECON_HEADER, RECON_CREDENTIAL)).andExpect(status().is4xxClientError());

        // page-size boundaries: 1, 2, exactly total, total+1 -> the same complete ascending set each time, no duplicates, no gaps
        List<String> all = jdbc.queryForList("SELECT event_id::text FROM audit_source_event ORDER BY event_id", String.class);
        for (int size : new int[] {1, 2, (int) total, (int) total + 1, 1000, 100000}) {
            assertThat(walkManifest(size)).as("page size " + size).isEqualTo(all);
        }
        // fingerprints and delivery state are the ledger's own
        JsonNode first = manifest(null, 1000).get("events").get(0);
        assertThat(first.get("fingerprint").asText()).isEqualTo(jdbc.queryForObject("SELECT fingerprint FROM audit_source_event WHERE event_id = ?::uuid", String.class, first.get("eventId").asText()).trim());
        assertThat(first.get("deliveryStatus").asText()).isEqualTo("PENDING");
        assertThat(first.get("publishedAt").isNull()).isTrue();
        // a manifest request writes nothing
        long events = total;
        manifest(null, 10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class)).isEqualTo(events);
    }

    @Test
    void sourcePointLookupReturnsTheStoredEnvelopeOrNotFoundAndItVerifiesCentrally() throws Exception {
        mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"ghost@example.test\",\"password\":\"x\"}"));
        String id = jdbc.queryForObject("SELECT event_id::text FROM audit_source_event LIMIT 1", String.class);
        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/events/" + id).header(RECON_HEADER, RECON_CREDENTIAL))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var verified = com.ticketing.audit.contract.EnvelopeVerifier.defaultVerifier(32768).verify(body);
        assertThat(verified.envelope().get("eventId")).isEqualTo(id);
        assertThat(verified.fingerprint()).isEqualTo(jdbc.queryForObject("SELECT fingerprint FROM audit_source_event WHERE event_id = ?::uuid", String.class, id).trim());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/audit-source/events/" + UUID.randomUUID()).header(RECON_HEADER, RECON_CREDENTIAL))
                .andExpect(status().isNotFound());
    }

    @Test
    void anUncommittedLedgerInsertIsInvisibleToTheManifestUntilItCommitsThenAppearsWithoutAnyWatermark() throws Exception {
        mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"seed@example.test\",\"password\":\"x\"}"));
        UUID held = new UUID(0L, 7L); // sorts before every existing id: a max-id/max-sequence watermark would never revisit it
        List<String> before = walkManifest(2);
        try (var con = jdbc.getDataSource().getConnection()) {
            con.setAutoCommit(false);
            try (var st = con.prepareStatement("INSERT INTO audit_source_event (event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?, '1.0', ?, '{}'::jsonb, now())")) {
                st.setObject(1, held);
                st.setString(2, "a".repeat(64));
                st.executeUpdate();
            }
            try (var st = con.prepareStatement("INSERT INTO audit_delivery_state (event_id) VALUES (?)")) {
                st.setObject(1, held);
                st.executeUpdate();
            }
            assertThat(walkManifest(2)).as("held transaction: not visible").doesNotContain(held.toString()).isEqualTo(before);
            con.commit();
        }
        List<String> after = walkManifest(2);
        assertThat(after).as("committed: visible in the next walk although its id sorts before everything already seen").contains(held.toString());
        assertThat(after).hasSize(before.size() + 1);
        assertThat(after.get(0)).isEqualTo(held.toString());
    }

    // ------------------------------------------------------------ helpers

    private UUID insertUser(String email, String... roles) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, status, email_verified) VALUES (?,?,?,?, 'ACTIVE', true)", id, email, encoder.encode(PASSWORD), "Test " + email);
        for (String role : roles) {
            jdbc.update("INSERT INTO user_roles (user_id, role) VALUES (?,?)", id, role);
        }
        return id;
    }

    private String login(String email) throws Exception {
        MvcResult res = mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk()).andReturn();
        return json.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private List<JsonNode> events(String action) {
        List<String> rows = jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = ? ORDER BY source_seq", String.class, action);
        List<JsonNode> out = new ArrayList<>();
        for (String r : rows) {
            try {
                out.add(json.readTree(r));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    private long countEvents(String action, String outcome) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = ? AND envelope->>'outcome' = ?", Long.class, action, outcome);
    }

    // ------------------------------------------------------------ wiring

    @Test
    void auditCollaboratorsAreWiredIntoTheBusinessServices() {
        assertThat(ReflectionTestUtils.getField(adminService, "auditRecorder")).isSameAs(recorder);
        assertThat(ReflectionTestUtils.getField(userService, "auditRecorder")).isSameAs(recorder);
        assertThat(ReflectionTestUtils.getField(lockoutRecorder, "auditRecorder")).isSameAs(recorder);
        assertThat(resolver).isNotNull();
    }

    // ------------------------------------------------------------ registration + login

    @Test
    void registrationRecordsOneSuccessEventAndADuplicateRegistrationLeavesNoFalseSuccess() throws Exception {
        String body = "{\"email\":\"new.user@example.test\",\"password\":\"" + PASSWORD + "\",\"fullName\":\"New User\"}";
        mvc.perform(post("/api/user/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        UUID id = jdbc.queryForObject("SELECT id FROM users WHERE email = 'new.user@example.test'", UUID.class);
        List<JsonNode> registered = events("USER_REGISTERED");
        assertThat(registered).hasSize(1);
        JsonNode e = registered.get(0);
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("resource").get("id").asText()).isEqualTo(id.toString());
        assertThat(e.get("actor").get("id").asText()).isEqualTo(id.toString());
        assertThat(e.toString()).doesNotContain("new.user@example.test").doesNotContain(PASSWORD).doesNotContain("password_hash");

        mvc.perform(post("/api/user/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        assertThat(events("USER_REGISTERED").stream().filter(n -> n.get("outcome").asText().equals("SUCCESS"))).as("the rejected duplicate leaves no success event").hasSize(1);
        List<JsonNode> denied = events("USER_REGISTERED").stream().filter(n -> n.get("outcome").asText().equals("DENIED")).toList();
        assertThat(denied).hasSize(1);
        assertThat(denied.get(0).get("reasonCode").asText()).isEqualTo("EMAIL_ALREADY_REGISTERED");
        assertThat(denied.get(0).get("actor").get("type").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(denied.get(0).get("resource").get("id").isNull()).as("the existing account is not identified").isTrue();
        assertThat(denied.get(0).toString()).doesNotContain("new.user@example.test");
    }

    @Test
    void wrongPasswordsRecordFailuresThenLockWithLegacyCorrelationIdsAndSuccessRecordsLogin() throws Exception {
        UUID id = insertUser("victim@example.test", "USER");
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"victim@example.test\",\"password\":\"wrong-password-" + i + "\"}")).andExpect(status().is4xxClientError());
        }
        assertThat(countEvents("LOGIN", "DENIED")).isEqualTo(5);
        assertThat(countEvents("LOGIN", "FAILURE")).isZero();
        List<JsonNode> locked = events("ACCOUNT_LOCKED");
        assertThat(locked).hasSize(1);
        JsonNode lock = locked.get(0);
        assertThat(lock.get("actor").get("type").asText()).isEqualTo("SYSTEM");
        assertThat(lock.get("resource").get("id").asText()).isEqualTo(id.toString());
        long legacyId = jdbc.queryForObject("SELECT id FROM security_event WHERE event_type LIKE '%LOCK%' ORDER BY id DESC LIMIT 1", Long.class);
        assertThat(lock.get("metadata").get("legacy_source").asText()).isEqualTo("security_event");
        assertThat(lock.get("metadata").get("legacy_id").asLong()).isEqualTo(legacyId);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, id)).isEqualTo("LOCKED");

        UUID other = insertUser("fine@example.test", "USER");
        login("fine@example.test");
        List<JsonNode> ok = events("LOGIN").stream().filter(n -> n.get("outcome").asText().equals("SUCCESS")).toList();
        assertThat(ok).hasSize(1);
        assertThat(ok.get(0).get("actor").get("id").asText()).isEqualTo(other.toString());
    }

    // ------------------------------------------------------------ LOGIN SUCCESS atomicity

    @Test
    void successfulLoginCommitsTheSessionAndTheMandatoryEventTogetherAndTheEventHoldsNoSecrets() throws Exception {
        UUID id = insertUser("atomic@example.test", "USER");
        MvcResult res = mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"atomic@example.test\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(res.getResponse().getContentAsString());
        String access = body.get("accessToken").asText();
        String refresh = body.get("refreshToken").asText();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, id)).isEqualTo(1);
        List<JsonNode> ok = events("LOGIN").stream().filter(n -> n.get("outcome").asText().equals("SUCCESS")).toList();
        assertThat(ok).hasSize(1);
        String envelope = ok.get(0).toString();
        assertThat(envelope).doesNotContain(access).doesNotContain(refresh).doesNotContain(PASSWORD).doesNotContain("atomic@example.test").doesNotContain("argon2");
        assertThat(ok.get(0).get("actor").get("id").asText()).isEqualTo(id.toString());
        // Kafka is unreachable in this context (127.0.0.1:1) and the relay is off: authentication does not depend on it
    }

    @Test
    void ifTheMandatoryLoginEventCannotBeCreatedNoCommittedSessionAndNoTokensExist() throws Exception {
        UUID id = insertUser("rollback@example.test", "USER");
        jdbc.update("UPDATE users SET failed_login_attempts = 2 WHERE id = ?", id);
        jdbc.execute("CREATE OR REPLACE FUNCTION it_fail_login_success() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.envelope->>'action' = 'LOGIN' AND NEW.envelope->>'outcome' = 'SUCCESS' THEN RAISE EXCEPTION 'injected audit failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER it_fail_login_success BEFORE INSERT ON audit_source_event FOR EACH ROW EXECUTE FUNCTION it_fail_login_success()");
        try {
            // the failure surfaces to the caller as a server error (MockMvc rethrows it); no response body with tokens is ever produced
            assertThatThrownBy(() -> mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"rollback@example.test\",\"password\":\"" + PASSWORD + "\"}")))
                    .hasStackTraceContaining("injected audit failure");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, id)).as("no session without its evidence").isZero();
            assertThat(countEvents("LOGIN", "SUCCESS")).isZero();
            assertThat(jdbc.queryForObject("SELECT failed_login_attempts FROM users WHERE id = ?", Integer.class, id)).as("state change rolled back with the event").isEqualTo(2);
        } finally {
            jdbc.execute("DROP TRIGGER it_fail_login_success ON audit_source_event");
            jdbc.execute("DROP FUNCTION it_fail_login_success()");
        }
        mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"rollback@example.test\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT failed_login_attempts FROM users WHERE id = ?", Integer.class, id)).isZero();
    }

    // ------------------------------------------------------------ DENIED login coverage

    private MvcResult loginAttempt(String email, String password) throws Exception {
        return mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andReturn();
    }

    @Test
    void unknownEmailAndWrongPasswordAreIndistinguishableToTheCallerButAuditedWithTheRightReasons() throws Exception {
        UUID id = insertUser("known@example.test", "USER");
        MvcResult unknown = loginAttempt("ghost.account@example.test", PASSWORD);
        MvcResult wrong = loginAttempt("known@example.test", "wrong-password-1");
        assertThat(unknown.getResponse().getStatus()).isEqualTo(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getContentAsString()).isEqualTo(wrong.getResponse().getContentAsString());

        List<JsonNode> denied = events("LOGIN");
        assertThat(denied).hasSize(2).allSatisfy(n -> {
            assertThat(n.get("outcome").asText()).isEqualTo("DENIED");
            assertThat(n.get("actor").get("type").asText()).as("the requester proved nothing").isEqualTo("UNAUTHENTICATED");
            assertThat(n.get("actor").get("id").isNull()).isTrue();
            assertThat(n.toString()).doesNotContain("ghost.account").doesNotContain("known@example.test").doesNotContain(PASSWORD).doesNotContain("wrong-password");
        });
        JsonNode unknownEvent = denied.stream().filter(n -> n.get("reasonCode").asText().equals("UNKNOWN_ACCOUNT")).findFirst().orElseThrow();
        assertThat(unknownEvent.get("resource").get("id").isNull()).isTrue();
        JsonNode wrongEvent = denied.stream().filter(n -> n.get("reasonCode").asText().equals("INVALID_CREDENTIALS")).findFirst().orElseThrow();
        assertThat(wrongEvent.get("resource").get("id").asText()).as("target account only as the resource").isEqualTo(id.toString());
    }

    @Test
    void lockedAndThrottledAccountsAreAuditedAsDeniedWithTheServerResolvedTargetAndNeverAsTheActor() throws Exception {
        UUID locked = insertUser("locked.one@example.test", "USER");
        jdbc.update("UPDATE users SET status = 'LOCKED' WHERE id = ?", locked);
        UUID throttled = insertUser("throttled.one@example.test", "USER");
        jdbc.update("UPDATE users SET password_throttle_until = now() + interval '10 minutes' WHERE id = ?", throttled);

        assertThat(loginAttempt("locked.one@example.test", PASSWORD).getResponse().getStatus()).isEqualTo(423);
        MvcResult t = loginAttempt("throttled.one@example.test", PASSWORD);
        assertThat(t.getResponse().getStatus()).isEqualTo(429);
        assertThat(t.getResponse().getHeader("Retry-After")).isNotNull();

        List<JsonNode> denied = events("LOGIN");
        assertThat(denied).hasSize(2);
        JsonNode lockedEvent = denied.stream().filter(n -> n.get("reasonCode").asText().equals("ACCOUNT_LOCKED")).findFirst().orElseThrow();
        JsonNode throttledEvent = denied.stream().filter(n -> n.get("reasonCode").asText().equals("ACCOUNT_THROTTLED")).findFirst().orElseThrow();
        assertThat(lockedEvent.get("resource").get("id").asText()).isEqualTo(locked.toString());
        assertThat(throttledEvent.get("resource").get("id").asText()).isEqualTo(throttled.toString());
        for (JsonNode n : denied) {
            assertThat(n.get("outcome").asText()).isEqualTo("DENIED");
            assertThat(n.get("actor").get("type").asText()).isEqualTo("UNAUTHENTICATED");
            assertThat(n.get("actor").get("id").isNull()).isTrue();
            assertThat(n.toString()).doesNotContain("@example.test");
        }
    }

    @Test
    void theAttemptThatLocksTheAccountIsRecordedExactlyOncePerKindNotTwice() throws Exception {
        UUID id = insertUser("once@example.test", "USER");
        for (int i = 0; i < 5; i++) {
            loginAttempt("once@example.test", "bad-password-" + i);
        }
        assertThat(countEvents("LOGIN", "DENIED")).as("5 wrong passwords = 5 events, the locking one is not doubled by the locked-account path").isEqualTo(5);
        assertThat(events("ACCOUNT_LOCKED")).hasSize(1);
        loginAttempt("once@example.test", PASSWORD); // a further attempt on the now locked account is its own denial
        assertThat(events("LOGIN").stream().filter(n -> n.get("reasonCode").asText().equals("ACCOUNT_LOCKED"))).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, id)).isEqualTo("LOCKED");
    }

    // ------------------------------------------------------------ approved DENIED deltas: refresh, resend, rate limit, 403

    @Autowired IdentityRefusalAuditor refusalAuditor;
    @Autowired AnonymousDenialBudget denialBudget;

    @Test
    void refreshIsAuditedOnSuccessAndOnDenial() throws Exception {
        UUID id = insertUser("refresher@example.test", "USER");
        MvcResult res = mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"refresher@example.test\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk()).andReturn();
        String refresh = json.readTree(res.getResponse().getContentAsString()).get("refreshToken").asText();
        mvc.perform(post("/api/user/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + refresh + "\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/user/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + refresh + "\"}")).andExpect(status().isUnauthorized());
        List<JsonNode> events = events("TOKEN_REFRESHED");
        assertThat(events).hasSize(2);
        JsonNode ok = events.stream().filter(n -> n.get("outcome").asText().equals("SUCCESS")).findFirst().orElseThrow();
        JsonNode denied = events.stream().filter(n -> n.get("outcome").asText().equals("DENIED")).findFirst().orElseThrow();
        assertThat(ok.get("actor").get("id").asText()).isEqualTo(id.toString());
        assertThat(denied.get("reasonCode").asText()).isEqualTo("INVALID_REFRESH_TOKEN");
        assertThat(denied.get("actor").get("type").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(events.toString()).doesNotContain(refresh);
    }

    @Test
    void verificationResendIsAuditedWhenATokenIsIssued() throws Exception {
        UUID id = insertUser("resend@example.test", "USER");
        jdbc.update("UPDATE users SET email_verified = false WHERE id = ?", id);
        String token = login("resend@example.test");
        mvc.perform(post("/api/user/email/verify/resend").header("Authorization", "Bearer " + token)).andExpect(status().is2xxSuccessful());
        List<JsonNode> events = events("EMAIL_VERIFICATION_REQUESTED");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(events.get(0).get("resource").get("id").asText()).isEqualTo(id.toString());
    }

    @Test
    void rateLimitRefusalsAreAuditedMandatoryIndividuallyAndSupplementaryThroughTheBudgetAndCarryNoIp() {
        refusalAuditor.rateLimited("/api/user/register", false);
        refusalAuditor.rateLimited("/api/user/password/forgot", false);
        refusalAuditor.rateLimited("/api/user/email/verify/resend", false);
        refusalAuditor.rateLimited("/api/user/login", false); // not a rate-limited route: nothing is recorded
        assertThat(events("USER_REGISTERED")).hasSize(1);
        assertThat(events("PASSWORD_RESET_REQUESTED")).hasSize(1);
        assertThat(events("EMAIL_VERIFICATION_REQUESTED")).hasSize(1);
        for (String action : List.of("USER_REGISTERED", "PASSWORD_RESET_REQUESTED", "EMAIL_VERIFICATION_REQUESTED")) {
            JsonNode e = events(action).get(0);
            assertThat(e.get("outcome").asText()).isEqualTo("DENIED");
            assertThat(e.get("reasonCode").asText()).isEqualTo("RATE_LIMITED");
            assertThat(e.get("metadata").get("window_seconds").asLong()).isPositive();
            assertThat(e.toString()).doesNotContain("127.0.0.1").doesNotContain("/api/user");
        }
    }

    @Test
    void mandatoryActionsCanNeverBeAggregatedByTheAnonymousBudget() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> denialBudget.recordDenied(
                AuditFact.of("USER_REGISTERED", "DENIED", AuditActor.unauthenticated(), "USER", null).reason("RATE_LIMITED").build()))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> denialBudget.recordDenied(
                AuditFact.of("ACCOUNT_LOCKED", "DENIED", AuditActor.unauthenticated(), "USER", null).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a403OnAnAdminMutationIsAuditedWithTheAuthenticatedActorAndTheDecisionIsUnchanged() throws Exception {
        UUID member = insertUser("plain.member@example.test", "USER");
        UUID target = insertUser("target.member@example.test", "USER");
        String token = login("plain.member@example.test");
        mvc.perform(patch("/api/user/admin/users/" + target + "/roles").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForList("SELECT role FROM user_roles WHERE user_id = ?", String.class, target)).containsExactly("USER");
        List<JsonNode> denied = events("ROLE_CHANGED");
        assertThat(denied).hasSize(1);
        assertThat(denied.get(0).get("outcome").asText()).isEqualTo("DENIED");
        assertThat(denied.get(0).get("reasonCode").asText()).isEqualTo("ACCESS_DENIED");
        assertThat(denied.get(0).get("actor").get("type").asText()).isEqualTo("USER");
        assertThat(denied.get(0).get("actor").get("id").asText()).isEqualTo(member.toString());
        assertThat(denied.get(0).get("resource").get("id").asText()).isEqualTo(target.toString());
    }

    @Test
    void anAuditFailureNeverChangesTheAccessDecision() throws Exception {
        insertUser("plain2.member@example.test", "USER");
        UUID target = insertUser("target2.member@example.test", "USER");
        String token = login("plain2.member@example.test");
        jdbc.execute("CREATE OR REPLACE FUNCTION it_fail_all() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'injected'; END $$");
        jdbc.execute("CREATE TRIGGER it_fail_all BEFORE INSERT ON audit_source_event FOR EACH ROW EXECUTE FUNCTION it_fail_all()");
        try {
            mvc.perform(patch("/api/user/admin/users/" + target + "/roles").header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"]}")).andExpect(status().isForbidden());
        } finally {
            jdbc.execute("DROP TRIGGER it_fail_all ON audit_source_event");
            jdbc.execute("DROP FUNCTION it_fail_all()");
        }
        assertThat(countEvents("ROLE_CHANGED", "DENIED")).isZero();
    }

    // ------------------------------------------------------------ admin actions: stable actor, atomicity, denial, failure

    @Test
    void adminRoleChangeIsAuditedInTheSameTransactionWithTheStableActorIdLegacyIdAndCorrelationId() throws Exception {
        UUID admin = insertUser("root@example.test", "USER", "ADMIN");
        UUID target = insertUser("member@example.test", "USER");
        String token = login("root@example.test");
        MvcResult res = mvc.perform(patch("/api/user/admin/users/" + target + "/roles").header("Authorization", "Bearer " + token)
                .header("X-Correlation-Id", "corr-it-0001").contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\",\"ORGANIZER\"]}"))
                .andExpect(status().isOk()).andReturn();
        assertThat(res.getResponse().getHeader("X-Correlation-Id")).isEqualTo("corr-it-0001");

        List<JsonNode> changed = events("ROLE_CHANGED");
        assertThat(changed).hasSize(1);
        JsonNode e = changed.get(0);
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("actor").get("id").asText()).as("stable account id, not the email").isEqualTo(admin.toString());
        assertThat(e.get("actor").get("authorizedRoles").toString()).contains("ADMIN");
        assertThat(e.get("resource").get("id").asText()).isEqualTo(target.toString());
        assertThat(e.get("correlationId").asText()).isEqualTo("corr-it-0001");
        assertThat(e.toString()).doesNotContain("root@example.test").doesNotContain("member@example.test");
        long legacy = jdbc.queryForObject("SELECT max(id) FROM admin_user_audit", Long.class);
        assertThat(e.get("metadata").get("legacy_source").asText()).isEqualTo("admin_user_audit");
        assertThat(e.get("metadata").get("legacy_id").asLong()).isEqualTo(legacy);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PENDING'", Long.class)).isEqualTo(
                jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class));
    }

    /** BATCH-12B: switching the legacy admin_user_audit writer off changes nothing about the audit event except that it carries no legacy link. */
    @Test
    void theLegacyAdminAuditWriterCanBeSwitchedOffWithoutLosingTheSourceEvent() throws Exception {
        insertUser("root2@example.test", "USER", "ADMIN");
        UUID target = insertUser("member2@example.test", "USER");
        String token = login("root2@example.test");
        Object service = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(adminService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "legacyWriterEnabled", false);
        try {
            mvc.perform(patch("/api/user/admin/users/" + target + "/roles").header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\",\"ORGANIZER\"]}")).andExpect(status().isOk());
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "legacyWriterEnabled", true);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_user_audit", Long.class)).isZero();
        List<JsonNode> changed = events("ROLE_CHANGED");
        assertThat(changed).hasSize(1);
        assertThat(changed.get(0).get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(changed.get(0).get("metadata").has("legacy_id")).isFalse();
        assertThat(jdbc.queryForList("SELECT role FROM user_roles WHERE user_id = ?", String.class, target)).contains("ORGANIZER");
    }

    @Test
    void lastAdminProtectionIsRecordedAsDeniedAfterTheBusinessTransactionRolledBackAndNoSuccessEventExists() throws Exception {
        UUID admin = insertUser("only@example.test", "USER", "ADMIN");
        String token = login("only@example.test");
        long legacyBefore = jdbc.queryForObject("SELECT count(*) FROM admin_user_audit", Long.class);
        mvc.perform(patch("/api/user/admin/users/" + admin + "/roles").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\"]}")).andExpect(status().isConflict());
        assertThat(countEvents("ROLE_CHANGED", "SUCCESS")).isZero();
        List<JsonNode> denied = events("ROLE_CHANGED");
        assertThat(denied).hasSize(1);
        assertThat(denied.get(0).get("outcome").asText()).isEqualTo("DENIED");
        assertThat(denied.get(0).get("reasonCode").asText()).isEqualTo("LAST_ADMIN_PROTECTION");
        assertThat(denied.get(0).get("actor").get("id").asText()).isEqualTo(admin.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_user_audit", Long.class)).as("rolled-back business change leaves no legacy row").isEqualTo(legacyBefore);
        assertThat(jdbc.queryForList("SELECT role FROM user_roles WHERE user_id = ?", String.class, admin)).contains("ADMIN");

        mvc.perform(patch("/api/user/admin/users/" + admin + "/status").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SUSPENDED\"}"));
        assertThat(countEvents("ACCOUNT_STATUS_CHANGED", "SUCCESS")).isZero();
    }

    @Test
    void unknownTargetIsRecordedAsFailure() throws Exception {
        insertUser("boss@example.test", "USER", "ADMIN");
        String token = login("boss@example.test");
        UUID ghost = UUID.randomUUID();
        mvc.perform(patch("/api/user/admin/users/" + ghost + "/status").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"LOCKED\"}")).andExpect(status().isNotFound());
        List<JsonNode> failures = events("ACCOUNT_STATUS_CHANGED");
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).get("outcome").asText()).isEqualTo("FAILURE");
        assertThat(failures.get(0).get("reasonCode").asText()).isEqualTo("TARGET_NOT_FOUND");
        assertThat(failures.get(0).get("resource").get("id").asText()).isEqualTo(ghost.toString());
    }

    @Test
    void invalidResetAndVerificationTokensAreRecordedAsUnauthenticatedFailures() throws Exception {
        mvc.perform(post("/api/user/password/reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"definitely-not-a-token\",\"newPassword\":\"" + PASSWORD + "\"}")).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/user/email/verify").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"nope\"}")).andExpect(status().is4xxClientError());
        List<JsonNode> reset = events("PASSWORD_RESET_COMPLETED");
        List<JsonNode> verify = events("EMAIL_VERIFIED");
        assertThat(reset).hasSize(1);
        assertThat(verify).hasSize(1);
        for (JsonNode n : List.of(reset.get(0), verify.get(0))) {
            assertThat(n.get("outcome").asText()).isEqualTo("FAILURE");
            assertThat(n.get("actor").get("type").asText()).isEqualTo("UNAUTHENTICATED");
            assertThat(n.get("reasonCode").asText()).isEqualTo("INVALID_TOKEN");
            assertThat(n.toString()).doesNotContain("definitely-not-a-token").doesNotContain("nope");
        }
    }

    // ------------------------------------------------------------ WP12-11: (action, outcome) pairs that had no executed assertion

    @Autowired com.ticketing.identity.application.port.TokenHashingPort tokenHashing;

    @Test
    void adminStatusChangeIsAuditedAsSuccessWithBeforeAfterAndAsDeniedForTheLastActiveAdmin() throws Exception {
        UUID admin = insertUser("status.admin@example.test", "USER", "ADMIN");
        UUID target = insertUser("status.target@example.test", "USER");
        String token = login("status.admin@example.test");
        mvc.perform(patch("/api/user/admin/users/" + target + "/status").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"LOCKED\"}")).andExpect(status().isOk());
        List<JsonNode> ok = events("ACCOUNT_STATUS_CHANGED");
        assertThat(ok).hasSize(1);
        JsonNode e = ok.get(0);
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("actor").get("id").asText()).isEqualTo(admin.toString());
        assertThat(e.get("resource").get("id").asText()).isEqualTo(target.toString());
        assertThat(e.get("before").get("status").asText()).isEqualTo("ACTIVE");
        assertThat(e.get("after").get("status").asText()).isEqualTo("LOCKED");
        assertThat(e.toString()).doesNotContain("@example.test");

        // the only active admin cannot lock itself: refused, rolled back, recorded as DENIED
        mvc.perform(patch("/api/user/admin/users/" + admin + "/status").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"LOCKED\"}")).andExpect(status().isConflict());
        assertThat(countEvents("ACCOUNT_STATUS_CHANGED", "DENIED")).isEqualTo(1);
        assertThat(countEvents("ACCOUNT_STATUS_CHANGED", "SUCCESS")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, admin)).isEqualTo("ACTIVE");
    }

    @Test
    void roleChangeOfAnUnknownTargetIsRecordedAsFailure() throws Exception {
        insertUser("role.ghost.admin@example.test", "USER", "ADMIN");
        String token = login("role.ghost.admin@example.test");
        UUID ghost = UUID.randomUUID();
        mvc.perform(patch("/api/user/admin/users/" + ghost + "/roles").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\"]}")).andExpect(status().isNotFound());
        List<JsonNode> failures = events("ROLE_CHANGED");
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).get("outcome").asText()).isEqualTo("FAILURE");
        assertThat(failures.get(0).get("reasonCode").asText()).isEqualTo("TARGET_NOT_FOUND");
    }

    @Test
    void successfulPasswordResetAndEmailVerificationAndResetRequestAreAuditedWithoutTheTokens() throws Exception {
        UUID id = insertUser("tokens@example.test", "USER");
        jdbc.update("UPDATE users SET email_verified = false WHERE id = ?", id);
        String resetRaw = "reset-" + UUID.randomUUID();
        String verifyRaw = "verify-" + UUID.randomUUID();
        jdbc.update("INSERT INTO user_tokens (id, user_id, token_hash, type, expires_at) VALUES (?,?,?,?, now() + interval '1 hour')", UUID.randomUUID(), id, tokenHashing.hash(resetRaw), "PASSWORD_RESET");
        jdbc.update("INSERT INTO user_tokens (id, user_id, token_hash, type, expires_at) VALUES (?,?,?,?, now() + interval '1 hour')", UUID.randomUUID(), id, tokenHashing.hash(verifyRaw), "EMAIL_VERIFICATION");
        mvc.perform(post("/api/user/password/reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + resetRaw + "\",\"newPassword\":\"An0ther!Passw0rd#2027\"}")).andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/user/email/verify").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + verifyRaw + "\"}")).andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/user/password/forgot").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"tokens@example.test\"}")).andExpect(status().is2xxSuccessful());
        for (String action : List.of("PASSWORD_RESET_COMPLETED", "EMAIL_VERIFIED", "PASSWORD_RESET_REQUESTED")) {
            List<JsonNode> ev = events(action);
            assertThat(ev).as(action).hasSize(1);
            assertThat(ev.get(0).get("outcome").asText()).as(action).isEqualTo("SUCCESS");
            assertThat(ev.get(0).get("resource").get("id").asText()).as(action).isEqualTo(id.toString());
            assertThat(ev.get(0).toString()).as(action).doesNotContain(resetRaw).doesNotContain(verifyRaw).doesNotContain("An0ther!").doesNotContain("tokens@example.test");
        }
    }

    // ------------------------------------------------------------ JWT actor resolution

    @Test
    void legacyJwtWithoutUidResolvesTheStableIdFromTheVerifiedSubjectAndNeverFromTheEmailString() throws Exception {
        UUID admin = insertUser("legacy.admin@example.test", "USER", "ADMIN");
        UUID target = insertUser("legacy.target@example.test", "USER");
        mvc.perform(patch("/api/user/admin/users/" + target + "/roles")
                .with(jwt().jwt(j -> j.subject("legacy.admin@example.test")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\",\"ORGANIZER\"]}")).andExpect(status().isOk());
        JsonNode e = events("ROLE_CHANGED").get(0);
        assertThat(e.get("actor").get("id").asText()).isEqualTo(admin.toString());
        assertThat(e.get("actor").get("id").asText()).doesNotContain("@");
    }

    @Test
    void uidClaimThatDisagreesWithTheSubjectAccountIsRejectedAndLeavesNoSuccessEvent() throws Exception {
        insertUser("mismatch.admin@example.test", "USER", "ADMIN");
        UUID target = insertUser("mismatch.target@example.test", "USER");
        mvc.perform(patch("/api/user/admin/users/" + target + "/roles")
                .with(jwt().jwt(j -> j.subject("mismatch.admin@example.test").claim("uid", UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\",\"ORGANIZER\"]}")).andExpect(status().isForbidden());
        assertThat(countEvents("ROLE_CHANGED", "SUCCESS")).isZero();
        assertThat(jdbc.queryForList("SELECT role FROM user_roles WHERE user_id = ?", String.class, target)).containsExactly("USER");
    }

    @Test
    void resolverOrderIsAuthorityThenUidClaimThenVerifiedLookupThenUnauthenticated() {
        UUID account = insertUser("resolver@example.test", "USER", "ORGANIZER");
        UUID claimed = UUID.randomUUID();
        Jwt withUid = token("resolver@example.test", claimed.toString());
        Jwt withoutUid = token("resolver@example.test", null);

        set(new JwtAuthenticationToken(withUid, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        AuditActor viaClaim = resolver.currentActor();
        assertThat(viaClaim.id()).isEqualTo(claimed.toString());
        assertThat(viaClaim.idSource()).isEqualTo("UID_CLAIM");

        JwtAuthenticationToken withDetails = new JwtAuthenticationToken(withUid, List.of(new SimpleGrantedAuthority("ROLE_ORGANIZER")));
        withDetails.setDetails(new com.ticketing.identity.config.CurrentIdentityAuthorityFilter.CurrentAuthorityDetails(true, "ACTIVE", account));
        set(withDetails);
        AuditActor viaAuthority = resolver.currentActor();
        assertThat(viaAuthority.id()).as("database-loaded authority wins over the token claim").isEqualTo(account.toString());
        assertThat(viaAuthority.idSource()).isEqualTo("AUTHORITY");
        assertThat(viaAuthority.roles()).containsExactly("ORGANIZER");

        set(new JwtAuthenticationToken(withoutUid, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        AuditActor viaLookup = resolver.currentActor();
        assertThat(viaLookup.id()).isEqualTo(account.toString());
        assertThat(viaLookup.idSource()).isEqualTo("AUTHORITY_LOOKUP");

        set(new JwtAuthenticationToken(token("nobody@example.test", null), List.of()));
        AuditActor unknown = resolver.currentActor();
        assertThat(unknown.type()).isEqualTo("UNAUTHENTICATED");
        assertThat(unknown.id()).isNull();

        set(new JwtAuthenticationToken(token("resolver@example.test", "not-a-uuid"), List.of()));
        assertThat(resolver.currentActor().id()).as("a malformed uid is not trusted; the verified lookup is used").isEqualTo(account.toString());

        SecurityContextHolder.clearContext();
        assertThat(resolver.currentActor().type()).isEqualTo("UNAUTHENTICATED");
    }

    // ------------------------------------------------------------ pool pressure

    @Test
    void concurrentDeniedAdminRequestsOnASmallPoolAllCompleteAndAreAllAudited() throws Exception {
        UUID admin = insertUser("pool.admin@example.test", "USER", "ADMIN");
        String token = login("pool.admin@example.test");
        int callers = 12; // pool size is 3: a nested REQUIRES_NEW design needs 2 connections per request and would stall here
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            results.add(pool.submit(() -> mvc.perform(patch("/api/user/admin/users/" + admin + "/roles").header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\"]}")).andReturn().getResponse().getStatus()));
        }
        for (Future<Integer> f : results) {
            assertThat(f.get(40, TimeUnit.SECONDS)).isEqualTo(409);
        }
        pool.shutdownNow();
        assertThat(countEvents("ROLE_CHANGED", "DENIED")).isEqualTo(callers);
        assertThat(countEvents("ROLE_CHANGED", "SUCCESS")).isZero();
    }

    // ------------------------------------------------------------ WP12-06 closure: outcome verification of two Identity SUCCESS events

    @Test
    void logoutRecordsRefreshTokenRevokedInTheSameTransactionAsTheRevocationAndRepeatsRecordNothing() throws Exception {
        UUID id = insertUser("logout@example.test", "USER");
        MvcResult res = mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"logout@example.test\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk()).andReturn();
        String refresh = json.readTree(res.getResponse().getContentAsString()).get("refreshToken").asText();
        String access = json.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", Long.class, id)).isEqualTo(1);
        String body = "{\"refreshToken\":\"" + refresh + "\"}";

        mvc.perform(post("/api/user/logout").header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());

        // business outcome: the token is revoked
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", Long.class, id)).isZero();
        // durable source event with actor/resource identity and a valid, secret-free payload
        List<JsonNode> ev = events("REFRESH_TOKEN_REVOKED");
        assertThat(ev).hasSize(1);
        JsonNode e = ev.get(0);
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("actor").get("type").asText()).isEqualTo("USER");
        assertThat(e.get("actor").get("id").asText()).isEqualTo(id.toString());
        assertThat(e.get("resource").get("type").asText()).isEqualTo("USER");
        assertThat(e.get("resource").get("id").asText()).isEqualTo(id.toString());
        assertThat(e.get("after").get("revoked").asBoolean()).isTrue();
        assertThat(e.get("metadata").get("reason").asText()).isEqualTo("LOGOUT");
        assertThat(e.toString()).doesNotContain(refresh);
        com.ticketing.audit.contract.EnvelopeVerifier.defaultVerifier(32768).verify(jdbc.queryForObject(
                "SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'REFRESH_TOKEN_REVOKED'", String.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state d JOIN audit_source_event e USING (event_id) WHERE e.envelope->>'action' = 'REFRESH_TOKEN_REVOKED' AND d.status = 'PENDING'", Long.class)).isEqualTo(1);
        // idempotence: logging out the already revoked token, or an unknown one, changes nothing and records nothing
        mvc.perform(post("/api/user/logout").header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        mvc.perform(post("/api/user/logout").header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"unknown-token\"}")).andExpect(status().isNoContent());
        assertThat(events("REFRESH_TOKEN_REVOKED")).hasSize(1);
    }

    @Test
    void repeatedWrongPasswordsOnTheOnlyActiveAdminThrottleInsteadOfLockingAndRecordAdminPasswordThrottled() throws Exception {
        UUID admin = insertUser("only.admin@example.test", "ADMIN");
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"only.admin@example.test\",\"password\":\"wrong-password-" + i + "\"}")).andExpect(status().is4xxClientError());
        }
        // business outcome: throttled, not locked
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, admin)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT password_throttle_until IS NOT NULL FROM users WHERE id = ?", Boolean.class, admin)).isTrue();
        assertThat(events("ACCOUNT_LOCKED")).isEmpty();
        List<JsonNode> ev = events("ADMIN_PASSWORD_THROTTLED");
        assertThat(ev).hasSize(1);
        JsonNode e = ev.get(0);
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("actor").get("type").asText()).isEqualTo("SYSTEM");
        assertThat(e.get("resource").get("type").asText()).isEqualTo("USER");
        assertThat(e.get("resource").get("id").asText()).isEqualTo(admin.toString());
        assertThat(e.get("before").get("failed_attempts").asInt()).isEqualTo(4);
        assertThat(e.get("after").get("throttle_seconds").asInt()).isEqualTo(15 * 60);
        long legacyId = jdbc.queryForObject("SELECT id FROM security_event WHERE event_type = 'FINAL_ADMIN_PASSWORD_THROTTLE' ORDER BY id DESC LIMIT 1", Long.class);
        assertThat(e.get("metadata").get("legacy_source").asText()).isEqualTo("security_event");
        assertThat(e.get("metadata").get("legacy_id").asLong()).isEqualTo(legacyId);
        com.ticketing.audit.contract.EnvelopeVerifier.defaultVerifier(32768).verify(jdbc.queryForObject(
                "SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'ADMIN_PASSWORD_THROTTLED'", String.class));
        // the correct password is refused while the throttle is active (the decision the event describes is in force)
        mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"only.admin@example.test\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().is4xxClientError());
    }

    // ------------------------------------------------------------ helpers

    private static Jwt token(String subject, String uid) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "none").subject(subject).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (uid != null) {
            b.claim("uid", uid);
        }
        return b.build();
    }

    private static void set(JwtAuthenticationToken t) {
        SecurityContextHolder.getContext().setAuthentication(t);
    }
}
