package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.service.TrustBundleService;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * BATCH-08 Phase 04: Sync v2, lease and trust bundle over the real Spring Security chain, controllers, services and PostgreSQL (Testcontainers).
 * Contract under test: docs/qa/batch-08/sync-contract-v2-frozen.json. Nothing here touches a shared Development database or broker.
 */
@AutoConfigureMockMvc
class Batch08OfflineSyncIT extends AdmissionITSupport {

    @org.springframework.beans.factory.annotation.Value("${ticketing.qr.private-key-path}") String qrKeyPath;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TrustBundleService bundles;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void authority() {
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> new CurrentAuthority("ACTIVE", ((Jwt) i.getArgument(0)).getClaimAsStringList("roles"), true));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject("admin@example.com").claim("email", "admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    @Test
    void anAdministratorDemotedInTheIdentityServiceLosesTheOfflineAuthorityLifecycleImmediately() throws Exception {
        // the (still valid) token says ADMIN, the current identity authority says USER: the filter re-reads the role, so the lifecycle endpoints refuse
        when(authority.resolve(any(Jwt.class))).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        UUID eventId = newEvent();
        var body = json.writeValueAsString(Map.of("eventId", eventId.toString(), "deviceId", UUID.randomUUID().toString()));
        assertThat(mvc.perform(post("/api/checkin/offline/designations").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/checkin/offline/designations/bundle-keys").with(admin())).andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    /** Event + registered device + ACTIVE designation (through the admin HTTP API). */
    private record Scene(UUID eventId, RegisteredDevice device, UUID designationId, int epoch, Ticket ticket) { }

    private Scene scene(int maxEntries) throws Exception {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t = ticket(eventId, newType(eventId, maxEntries).getTicketTypeId());
        RegisteredDevice d = device(eventId);
        JsonNode des = body(mvc.perform(post("/api/checkin/offline/designations").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("eventId", eventId.toString(), "deviceId", d.device().getDeviceId().toString())))).andReturn(), 201);
        UUID designationId = UUID.fromString(des.get("designationId").asText());
        body(mvc.perform(post("/api/checkin/offline/designations/" + designationId + "/activate").with(admin())).andReturn(), 200);
        return new Scene(eventId, d, designationId, des.get("epoch").asInt(), t);
    }

    private JsonNode body(MvcResult r, int expectedStatus) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expectedStatus);
        return json.readTree(r.getResponse().getContentAsString());
    }

    /** The device's claimed scan time: safely before every authority boundary created in these tests. */
    private static final Instant AT = Instant.now().minusSeconds(300);

    private static Map<String, Object> itemAt(UUID key, long seq, String kind, String decision, String qr, Instant at) {
        return Map.of("idempotencyKey", key.toString(), "seq", seq, "kind", kind, "localDecision", decision, "localReason", "R", "qrPayload", qr, "clientCheckinAt", at.toString());
    }

    private static Map<String, Object> item(UUID key, long seq, String kind, String decision, String qr) {
        return Map.of("idempotencyKey", key.toString(), "seq", seq, "kind", kind, "localDecision", decision, "localReason", "R", "qrPayload", qr,
                "clientCheckinAt", AT.toString());
    }

    private MvcResult sync(String key, Scene s, UUID batchId, boolean closing, List<Map<String, Object>> items) throws Exception {
        return sync(key, s.designationId(), s.epoch(), batchId, closing, items);
    }

    private MvcResult sync(String key, UUID designationId, int epoch, UUID batchId, boolean closing, List<Map<String, Object>> items) throws Exception {
        return mvc.perform(post("/api/checkin/offline/sync").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("batchId", batchId.toString(), "designationId", designationId.toString(), "authorityEpoch", epoch, "closing", closing, "items", items)))).andReturn();
    }

    private long observations(UUID designationId) {
        return count("SELECT count(*) FROM offline_observations WHERE designation_id = ?", designationId);
    }

    // ---------------------------------------------------------------------------------------------------------------- Rule S0

    @Test
    void onlyAProvisionalAdmitReachesTheEngineAndEverythingElseIsARecordedClaim() throws Exception {
        Scene s = scene(1);
        UUID kAdmit = UUID.randomUUID(), kDeny = UUID.randomUUID(), kNone = UUID.randomUUID(), kBad = UUID.randomUUID(), kForged = UUID.randomUUID();
        JsonNode r = body(sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false, List.of(
                item(kAdmit, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()),
                item(kDeny, 2, "OBSERVATION", "PROVISIONAL_DENY", s.ticket().getQrPayload()),
                item(kNone, 3, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()),
                item(kBad, 4, "OBSERVATION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()),
                item(kForged, 5, "ADMISSION", "PROVISIONAL_ADMIT", "garbage.payload.signature"))), 200);
        JsonNode items = r.get("items");
        assertThat(items.get(0).get("status").asText()).isEqualTo("ACKED");
        assertThat(items.get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(items.get(1).get("outcome").asText()).isEqualTo("RECORDED");
        assertThat(items.get(2).get("outcome").asText()).isEqualTo("RECORDED");
        assertThat(items.get(3).get("status").asText()).isEqualTo("REJECTED");
        assertThat(items.get(3).get("error").asText()).isEqualTo("NOT_ELIGIBLE");
        assertThat(items.get(4).get("outcome").asText()).as("a client claim never overrides the server's signature check").isEqualTo("INVALID_SIGNATURE");
        assertThat(accepted(s.ticket().getTicketId())).as("exactly one admission, from the engine").isEqualTo(1);
        assertThat(count("SELECT count(*) FROM offline_observations WHERE idempotency_key IN (?, ?) AND checkin_record_id IS NULL", kDeny, kNone))
                .as("observations never create checkin_records rows").isEqualTo(2);
        assertThat(count("SELECT count(*) FROM offline_observations WHERE idempotency_key = ? AND checkin_record_id IS NOT NULL", kAdmit)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM offline_observations WHERE idempotency_key = ?", kBad)).as("rejected item stores nothing").isZero();
    }

    @Test
    void anOfflineAdmissionOfAnAlreadyAdmittedTicketIsTheEnginesDuplicate() throws Exception {
        Scene s = scene(1);
        assertThat(scan(s.device().plaintextApiKey(), s.ticket().getQrPayload()).getOutcome().name()).isEqualTo("ACCEPTED");
        JsonNode r = body(sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false,
                List.of(item(UUID.randomUUID(), 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()))), 200);
        assertThat(r.get("items").get(0).get("status").asText()).isEqualTo("ACKED");
        assertThat(r.get("items").get(0).get("outcome").asText()).as("the provisional decision lost to the authoritative one").isEqualTo("DUPLICATE");
        assertThat(accepted(s.ticket().getTicketId())).isEqualTo(1);
    }

    // ---------------------------------------------------------------------------------------------------------------- idempotency

    @Test
    void replayingTheWholeBatchIsSafeAndAConflictingReuseIsRefused() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        UUID batch = UUID.randomUUID(), k1 = UUID.randomUUID(), k2 = UUID.randomUUID();
        List<Map<String, Object>> items = List.of(item(k1, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()), item(k2, 2, "OBSERVATION", "PROVISIONAL_DENY", s.ticket().getQrPayload()));
        JsonNode first = body(sync(key, s, batch, false, items), 200);
        JsonNode again = body(sync(key, s, batch, false, items), 200);
        assertThat(again.get("items")).isEqualTo(first.get("items"));
        assertThat(accepted(s.ticket().getTicketId())).isEqualTo(1);
        assertThat(observations(s.designationId())).isEqualTo(2);
        // same batch id, different content
        assertThat(sync(key, s, batch, false, List.of(items.get(0))).getResponse().getStatus()).isEqualTo(409);
        // same item key, different payload
        JsonNode conflict = body(sync(key, s, UUID.randomUUID(), false, List.of(item(k2, 2, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()))), 200);
        assertThat(conflict.get("items").get(0).get("status").asText()).isEqualTo("REJECTED");
        assertThat(conflict.get("items").get(0).get("error").asText()).isEqualTo("CHECKIN_REQUEST_CONFLICT");
        // different key, same sequence number
        JsonNode seq = body(sync(key, s, UUID.randomUUID(), false, List.of(item(UUID.randomUUID(), 2, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()))), 200);
        assertThat(seq.get("items").get(0).get("error").asText()).isEqualTo("OFFLINE_SEQ_CONFLICT");
        assertThat(observations(s.designationId())).as("conflicts stored nothing new").isEqualTo(2);
    }

    @Test
    void watermarkIsInformationalAndGapsAreReported() throws Exception {
        Scene s = scene(1);
        JsonNode r = body(sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false, List.of(
                item(UUID.randomUUID(), 1, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()),
                item(UUID.randomUUID(), 2, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()),
                item(UUID.randomUUID(), 5, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()))), 200);
        assertThat(r.get("watermark").asLong()).isEqualTo(2);
        assertThat(r.get("gaps")).extracting(JsonNode::asLong).containsExactly(3L, 4L);
        assertThat(r.get("authority").get("state").asText()).isEqualTo("ACTIVE");
        assertThat(r.get("closeCandidate").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------------------------------------------------------- batch-level refusals

    @Test
    void unknownAndRevokedDevicesAreRefusedBeforeAnythingIsReadOrStored() throws Exception {
        Scene s = scene(1);
        UUID k = UUID.randomUUID();
        var items = List.of(item(k, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()));
        assertThat(sync("no-such-key", s, UUID.randomUUID(), false, items).getResponse().getStatus()).isEqualTo(401);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/checkin/devices/" + s.device().device().getDeviceId() + "/revoke").with(admin())).andReturn();
        MvcResult revoked = sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false, items);
        assertThat(revoked.getResponse().getStatus()).isEqualTo(403);
        assertThat(json.readTree(revoked.getResponse().getContentAsString()).get("code").asText()).isEqualTo("DEVICE_REVOKED");
        assertThat(observations(s.designationId())).as("a revoked device's batch stores nothing: the client keeps its queue").isZero();
        assertThat(accepted(s.ticket().getTicketId())).isZero();
        assertThat(count("SELECT count(*) FROM offline_sync_batches WHERE designation_id = ?", s.designationId())).isZero();
    }

    @Test
    void aWrongEpochOrForeignDesignationOrNeverActivatedAuthorityIsRefused() throws Exception {
        Scene s = scene(1);
        var items = List.of(item(UUID.randomUUID(), 1, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()));
        assertThat(sync(s.device().plaintextApiKey(), s.designationId(), s.epoch() + 1, UUID.randomUUID(), false, items).getResponse().getStatus()).isEqualTo(403);
        assertThat(sync(s.device().plaintextApiKey(), UUID.randomUUID(), 1, UUID.randomUUID(), false, items).getResponse().getStatus()).isEqualTo(403);
        Scene other = scene(1); // another event's device must not use this authority
        assertThat(sync(other.device().plaintextApiKey(), s.designationId(), s.epoch(), UUID.randomUUID(), false, items).getResponse().getStatus()).isEqualTo(403);
        assertThat(sync(s.device().plaintextApiKey(), s.designationId(), s.epoch(), UUID.randomUUID(), false, List.of()).getResponse().getStatus()).isEqualTo(400);
        assertThat(observations(s.designationId())).isZero();
    }

    @Test
    void aRevokedAuthorityMayStillReconcileAndAClosingSyncIsACloseCandidateOnlyWhenEverythingIsAcked() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        body(sync(key, s, UUID.randomUUID(), false, List.of(item(UUID.randomUUID(), 1, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()))), 200);
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/revoke").with(admin())).andReturn(), 200);
        JsonNode closing = body(sync(key, s, UUID.randomUUID(), true, List.of(item(UUID.randomUUID(), 2, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload()))), 200);
        assertThat(closing.get("items").get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(closing.get("authority").get("state").asText()).isEqualTo("REVOKED");
        assertThat(closing.get("closeCandidate").asBoolean()).isTrue();
        // closing evidence is the operator's explicit act: the sync itself never closes
        assertThat(jdbc.queryForObject("SELECT state FROM offline_designations WHERE designation_id = ?", String.class, s.designationId())).isEqualTo("REVOKED");
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/close").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("evidenceKind", "E1", "evidenceRef", "closing-sync")))).andReturn(), 200);
        assertThat(sync(key, s, UUID.randomUUID(), false, List.of(item(UUID.randomUUID(), 3, "OBSERVATION", "NO_DECISION", s.ticket().getQrPayload()))).getResponse().getStatus())
                .as("a CLOSED authority accepts nothing").isEqualTo(403);
    }

    @Test
    void adminDesignationEndpointsAreNotAvailableToADeviceOrAnAnonymousCaller() throws Exception {
        assertThat(mvc.perform(post("/api/checkin/offline/designations").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(post("/api/checkin/offline/designations").with(jwt().jwt(j -> j.subject("u").claim("email", "u@example.com").claim("roles", List.of("USER"))).authorities(new SimpleGrantedAuthority("ROLE_USER")))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void aDeviceDiscoversOnlyItsOwnOpenAuthority() throws Exception {
        Scene s = scene(1);
        JsonNode mine = body(mvc.perform(post("/api/checkin/offline/authority").header("X-Device-Key", s.device().plaintextApiKey())).andReturn(), 200).get("authority");
        assertThat(mine.get("designationId").asText()).isEqualTo(s.designationId().toString());
        assertThat(mine.get("epoch").asInt()).isEqualTo(s.epoch());
        assertThat(mine.get("state").asText()).isEqualTo("ACTIVE");
        assertThat(body(mvc.perform(post("/api/checkin/offline/authority").header("X-Device-Key", device(newEvent()).plaintextApiKey())).andReturn(), 200).get("authority").isNull()).isTrue();
        assertThat(mvc.perform(post("/api/checkin/offline/authority").header("X-Device-Key", "nope")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    // ---------------------------------------------------------------------------------------------------------------- lease

    @Test
    void theLeaseIsExtendedOnlyForAnActiveAuthorityAndRevocationIsReportedToTheDevice() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        var req = Map.of("designationId", s.designationId().toString(), "authorityEpoch", s.epoch());
        JsonNode a = body(mvc.perform(post("/api/checkin/offline/lease").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req))).andReturn(), 200);
        assertThat(a.get("leaseGranted").asBoolean()).isTrue();
        assertThat(Instant.parse(a.get("leaseNotAfter").asText())).isAfter(Instant.parse(a.get("serverTime").asText()));
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/revoke").with(admin())).andReturn(), 200);
        JsonNode b = body(mvc.perform(post("/api/checkin/offline/lease").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req))).andReturn(), 200);
        assertThat(b.get("leaseGranted").asBoolean()).isFalse();
        assertThat(b.get("state").asText()).isEqualTo("REVOKED");
        assertThat(b.get("leaseNotAfter").isNull()).isTrue();
        assertThat(mvc.perform(post("/api/checkin/offline/lease").header("X-Device-Key", "bad").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req))).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    // ---------------------------------------------------------------------------------------------------------------- trust bundle

    @Test
    void theBundleFailsClosedWithoutAKeyAndIsVerifiableAgainstThePinnedKeyWhenConfigured() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        var req = json.writeValueAsString(Map.of("designationId", s.designationId().toString(), "authorityEpoch", s.epoch()));
        assertThat(mvc.perform(post("/api/checkin/offline/bundle").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON).content(req)).andReturn().getResponse().getStatus())
                .as("no signing key configured: fail closed").isEqualTo(503);

        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        Path pem = Files.createTempFile("b08-bundle-key", ".pem");
        try {
            Files.writeString(pem, "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n");
            ReflectionTestUtils.setField(bundles, "keyPath", pem.toString());
            ReflectionTestUtils.setField(bundles, "keyId", "b08-test-bundle-key");
            ReflectionTestUtils.setField(bundles, "signingKey", null);
            // the ticket is voided after activation: a refreshed snapshot (admin) must carry it
            jdbc.update("UPDATE tickets SET status = 'VOID' WHERE ticket_id = ?", s.ticket().getTicketId());
            body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/snapshot").with(admin())).andReturn(), 200);

            String authorityBefore = jdbc.queryForObject("SELECT state || '|' || authority_epoch || '|' || coalesce(lease_not_after::text,'') || '|' || coalesce(state_changed_at::text,'') FROM offline_designations WHERE designation_id = ?", String.class, s.designationId());
            Instant issuedAfter = Instant.now();
            JsonNode out = body(mvc.perform(post("/api/checkin/offline/bundle").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON).content(req)).andReturn(), 200);
            JWSObject jws = JWSObject.parse(out.get("bundle").asText());
            assertThat(jws.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
            Map<String, Object> pinned = bundles.pinnedVerificationKeys().get(0).jwk();
            assertThat(jws.getHeader().getKeyID()).isEqualTo("b08-test-bundle-key");
            assertThat(pinned).doesNotContainKey("d");
            assertThat(jws.verify(new RSASSAVerifier(RSAKey.parse(pinned)))).as("verifies with the pinned public key").isTrue();
            assertThat(jws.verify(new RSASSAVerifier((java.security.interfaces.RSAPublicKey) g.generateKeyPair().getPublic()))).as("and with no other").isFalse();
            JsonNode claims = json.readTree(jws.getPayload().toString());
            assertThat(claims.get("designationId").asText()).isEqualTo(s.designationId().toString());
            assertThat(claims.get("eventId").asText()).isEqualTo(s.eventId().toString());
            assertThat(claims.get("authorityEpoch").asInt()).isEqualTo(s.epoch());
            assertThat(claims.get("snapshotVersion").asInt()).isEqualTo(2);
            assertThat(claims.get("deniedTicketIds")).extracting(JsonNode::asText).contains(s.ticket().getTicketId().toString());
            assertThat(claims.get("notAfter").asLong()).isGreaterThan(claims.get("notBefore").asLong());
            // F8-23 / Phase 06 time safety: the 60 s back-dating is an acceptance tolerance of the BUNDLE only. It does not move the end of the bundle, and issuing a
            // bundle changes neither the authority state, its epoch, its lease nor its start (state_changed_at).
            long ttlMs = ((Number) ReflectionTestUtils.getField(bundles, "ttlSeconds")).longValue() * 1000;
            assertThat(claims.get("notBefore").asLong()).isLessThanOrEqualTo(issuedAfter.toEpochMilli() - 59_000).isGreaterThanOrEqualTo(issuedAfter.toEpochMilli() - 60_000 - 5_000);
            assertThat(claims.get("notAfter").asLong() - claims.get("notBefore").asLong()).isEqualTo(ttlMs + 60_000);
            assertThat(claims.get("notAfter").asLong()).as("notAfter = issue instant + ttl, never extended").isLessThanOrEqualTo(Instant.now().toEpochMilli() + ttlMs);
            assertThat(jdbc.queryForObject("SELECT state || '|' || authority_epoch || '|' || coalesce(lease_not_after::text,'') || '|' || coalesce(state_changed_at::text,'') FROM offline_designations WHERE designation_id = ?", String.class, s.designationId())).isEqualTo(authorityBefore);
            assertThat(claims.get("qrKeys").get(0).get("kid").asText()).isEqualTo("ticket-service-key-1");
            assertThat(claims.toString()).as("no private key material").doesNotContain("\"d\":").doesNotContain("\"p\":");
            // a different device cannot obtain this authority's bundle
            assertThat(mvc.perform(post("/api/checkin/offline/bundle").header("X-Device-Key", scene(1).device().plaintextApiKey()).contentType(MediaType.APPLICATION_JSON).content(req)).andReturn().getResponse().getStatus()).isEqualTo(403);
        } finally {
            resetBundleKey();
            Files.deleteIfExists(pem);
        }
    }

    private void resetBundleKey() {
        ReflectionTestUtils.setField(bundles, "keyPath", "");
        ReflectionTestUtils.setField(bundles, "keyId", "");
        ReflectionTestUtils.setField(bundles, "retiringKeys", "");
        ReflectionTestUtils.setField(bundles, "signingKey", null);
    }

    private static String pkcs8Pem(KeyPair kp) {
        return "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
    }

    private static String publicPem(KeyPair kp) {
        return "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n";
    }

    private static String sha256Hex(String s) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    // ---------------------------------------------------------------------------------------------------------------- key management

    @Test
    void invalidBundleKeyConfigurationFailsClosedAndRotationKeepsOldKeysPinnable() throws Exception {
        Scene s = scene(1);
        var req = json.writeValueAsString(Map.of("designationId", s.designationId().toString(), "authorityEpoch", s.epoch()));
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair current = g.generateKeyPair(), retiring = g.generateKeyPair();
        Path cur = Files.createTempFile("b08-cur", ".pem"), ret = Files.createTempFile("b08-ret", ".pem"), junk = Files.createTempFile("b08-junk", ".pem");
        try {
            Files.writeString(cur, pkcs8Pem(current));
            Files.writeString(ret, publicPem(retiring));
            Files.writeString(junk, "not a key");
            Runnable[] bad = {
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", cur.toString()); ReflectionTestUtils.setField(bundles, "keyId", ""); },                    // no explicit kid
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", junk.toString()); ReflectionTestUtils.setField(bundles, "keyId", "k"); },                // unreadable key
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", qrKeyPath); ReflectionTestUtils.setField(bundles, "keyId", "k"); },                      // the ticket QR key must never sign bundles
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", cur.toString()); ReflectionTestUtils.setField(bundles, "keyId", "k"); ReflectionTestUtils.setField(bundles, "retiringKeys", "k=" + ret); },  // retiring reuses the current kid
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", cur.toString()); ReflectionTestUtils.setField(bundles, "keyId", "k"); ReflectionTestUtils.setField(bundles, "retiringKeys", "old=" + junk); }, // unreadable retiring key
                    () -> { ReflectionTestUtils.setField(bundles, "keyPath", "/no/such/file.pem"); ReflectionTestUtils.setField(bundles, "keyId", "k"); },
            };
            for (int i = 0; i < bad.length; i++) {
                resetBundleKey();
                bad[i].run();
                assertThat(mvc.perform(post("/api/checkin/offline/bundle").header("X-Device-Key", s.device().plaintextApiKey()).contentType(MediaType.APPLICATION_JSON).content(req)).andReturn().getResponse().getStatus())
                        .as("invalid configuration #" + i + " issues nothing").isEqualTo(503);
                assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/checkin/offline/designations/bundle-keys").with(admin())).andReturn().getResponse().getStatus()).isEqualTo(503);
            }
            // valid, with one retiring key: the provisioning list has both, the current one first, with RFC 7638 fingerprints
            resetBundleKey();
            ReflectionTestUtils.setField(bundles, "keyPath", cur.toString());
            ReflectionTestUtils.setField(bundles, "keyId", "bundle-2");
            ReflectionTestUtils.setField(bundles, "retiringKeys", "bundle-1=" + ret);
            JsonNode keys = json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/checkin/offline/designations/bundle-keys").with(admin())).andReturn().getResponse().getContentAsString());
            assertThat(keys).hasSize(2);
            assertThat(keys.get(0).get("kid").asText()).isEqualTo("bundle-2");
            assertThat(keys.get(0).get("current").asBoolean()).isTrue();
            assertThat(keys.get(1).get("kid").asText()).isEqualTo("bundle-1");
            assertThat(keys.toString()).as("public material only").doesNotContain("\"d\":");
            java.security.interfaces.RSAPublicKey pub = (java.security.interfaces.RSAPublicKey) current.getPublic();
            String e = Base64.getUrlEncoder().withoutPadding().encodeToString(pub.getPublicExponent().toByteArray());
            String n = Base64.getUrlEncoder().withoutPadding().encodeToString(stripSign(pub.getModulus().toByteArray()));
            assertThat(keys.get(0).get("fingerprint").asText()).isEqualTo(sha256Hex("{\"e\":\"" + e + "\",\"kty\":\"RSA\",\"n\":\"" + n + "\"}"));
        } finally {
            resetBundleKey();
            Files.deleteIfExists(cur); Files.deleteIfExists(ret); Files.deleteIfExists(junk);
        }
    }

    private static byte[] stripSign(byte[] b) {
        return b.length > 1 && b[0] == 0 ? java.util.Arrays.copyOfRange(b, 1, b.length) : b;
    }

    // ---------------------------------------------------------------------------------------------------------------- decision matrix

    @Test
    void anObservationClaimedAfterTheAuthorityEndedNeverReachesTheEngineAndASyncNeverRevivesTheAuthority() throws Exception {
        Scene s = scene(1);
        Ticket second = ticket(s.eventId(), s.ticket().getTicketTypeId());
        String key = s.device().plaintextApiKey();
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/expire").with(admin())).andReturn(), 200);
        UUID before = UUID.randomUUID(), after = UUID.randomUUID(), afterObs = UUID.randomUUID();
        JsonNode r = body(sync(key, s, UUID.randomUUID(), false, List.of(
                itemAt(before, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT),
                itemAt(after, 2, "ADMISSION", "PROVISIONAL_ADMIT", second.getQrPayload(), Instant.now().plusSeconds(120)),
                itemAt(afterObs, 3, "OBSERVATION", "PROVISIONAL_DENY", second.getQrPayload(), Instant.now().plusSeconds(121)))), 200);
        assertThat(r.get("items").get(0).get("outcome").asText()).as("before the boundary: the engine decides (late delivery is reconciliation)").isEqualTo("ACCEPTED");
        assertThat(r.get("items").get(1).get("outcome").asText()).as("after the boundary: no admission").isEqualTo("NOT_AUTHORIZED");
        assertThat(r.get("items").get(2).get("outcome").asText()).isEqualTo("RECORDED");
        assertThat(accepted(second.getTicketId())).isZero();
        assertThat(count("SELECT count(*) FROM offline_observations WHERE idempotency_key IN (?, ?) AND reconciliation_status = 'AFTER_AUTHORITY' AND checkin_record_id IS NULL", after, afterObs)).isEqualTo(2);
        assertThat(r.get("authority").get("state").asText()).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT state FROM offline_designations WHERE designation_id = ?", String.class, s.designationId())).as("sync never reactivates").isEqualTo("EXPIRED");
        assertThat(r.get("closeCandidate").asBoolean()).as("a batch containing NOT_AUTHORIZED is never an E1 candidate").isFalse();
        // delivering it again changes nothing
        JsonNode again = body(sync(key, s, UUID.randomUUID(), false, List.of(itemAt(after, 2, "ADMISSION", "PROVISIONAL_ADMIT", second.getQrPayload(), Instant.now().plusSeconds(120)))), 200);
        assertThat(again.get("items").get(0).get("status").asText()).isEqualTo("REJECTED"); // same key, different claimed time: identity conflict, not a second decision
        assertThat(accepted(second.getTicketId())).isZero();
        // E1 is unavailable: no closing batch was a candidate
        assertThat(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/close").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("evidenceKind", "E1", "evidenceRef", "operator says so")))).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void anActiveAuthorityWhoseLeaseRanOutCannotAdmitBeyondTheLeaseUntilAHeartbeatRenewsIt() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        jdbc.update("UPDATE offline_designations SET lease_not_after = ? WHERE designation_id = ?", java.sql.Timestamp.from(Instant.now().minusSeconds(600)), s.designationId());
        JsonNode r = body(sync(key, s, UUID.randomUUID(), false, List.of(itemAt(UUID.randomUUID(), 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), Instant.now().minusSeconds(60)))), 200);
        assertThat(r.get("items").get(0).get("outcome").asText()).as("claimed after the lease ended").isEqualTo("NOT_AUTHORIZED");
        assertThat(accepted(s.ticket().getTicketId())).isZero();
        // a claim made inside the (old) lease is still reconciled by the engine
        JsonNode inside = body(sync(key, s, UUID.randomUUID(), false, List.of(itemAt(UUID.randomUUID(), 2, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), Instant.now().minusSeconds(700)))), 200);
        assertThat(inside.get("items").get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
        var req = Map.of("designationId", s.designationId().toString(), "authorityEpoch", s.epoch());
        JsonNode lease = body(mvc.perform(post("/api/checkin/offline/lease").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req))).andReturn(), 200);
        assertThat(lease.get("leaseGranted").asBoolean()).isTrue();
        assertThat(Instant.parse(lease.get("leaseNotAfter").asText())).isAfter(Instant.now());
    }

    // ---------------------------------------------------------------------------------------------------------------- revoked-device recovery

    @Test
    void aRevokedDevicesQueueIsRecoveredForReviewNeverAdmittedNeverAutoReconciledAndOnlyCessationClosesIt() throws Exception {
        Scene s = scene(1);
        UUID k1 = UUID.randomUUID(), k2 = UUID.randomUUID();
        var items = List.of(itemAt(k1, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT), itemAt(k2, 2, "OBSERVATION", "PROVISIONAL_DENY", s.ticket().getQrPayload(), AT));
        String payload = json.writeValueAsString(Map.of("items", items));
        // an ACTIVE device must use its own channel
        assertThat(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/recovery-import").with(admin()).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus()).isEqualTo(403);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/checkin/devices/" + s.device().device().getDeviceId() + "/revoke").with(admin())).andReturn();
        assertThat(sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false, items).getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/recovery-import").contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus()).isEqualTo(401);
        JsonNode r = body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/recovery-import").with(admin()).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn(), 200);
        assertThat(r.get("items")).extracting(n -> n.get("outcome").asText()).containsExactly("RECORDED", "RECORDED");
        assertThat(accepted(s.ticket().getTicketId())).as("a recovered claim is never an admission").isZero();
        assertThat(count("SELECT count(*) FROM offline_observations WHERE designation_id = ? AND reconciliation_status = 'RECOVERED_FOR_REVIEW' AND recovered_by = 'admin@example.com' AND checkin_record_id IS NULL", s.designationId())).isEqualTo(2);
        // replaying the same file is safe
        JsonNode again = body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/recovery-import").with(admin()).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn(), 200);
        assertThat(again.get("items")).extracting(n -> n.get("status").asText()).containsExactly("ACKED", "ACKED");
        assertThat(observations(s.designationId())).isEqualTo(2);
        JsonNode review = json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/checkin/offline/designations/" + s.designationId() + "/review").with(admin())).andReturn().getResponse().getContentAsString());
        assertThat(review).hasSize(2);
        assertThat(review.get(0).get("reconciliationStatus").asText()).isEqualTo("RECOVERED_FOR_REVIEW");
        // the designation is not reconciled by the import; revoke it, E1 is refused for a revoked device, E2 closes it as CESSATION (never RECONCILED)
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/revoke").with(admin())).andReturn(), 200);
        assertThat(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/close").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("evidenceKind", "E1", "evidenceRef", "x")))).andReturn().getResponse().getStatus()).isEqualTo(400);
        body(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/close").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("evidenceKind", "E2", "evidenceRef", "reviewed 2 recovered observations; no admission proven")))).andReturn(), 200);
        assertThat(jdbc.queryForObject("SELECT resolution FROM offline_designations WHERE designation_id = ?", String.class, s.designationId())).isEqualTo("CESSATION");
    }

    // ---------------------------------------------------------------------------------------------------------------- concurrency, lost response, linkage

    @Test
    void concurrentDuplicateDeliveryOfTheSameBatchProducesOneAdmissionOneObservationAndIdenticalAnswers() throws Exception {
        Scene s = scene(1);
        String key = s.device().plaintextApiKey();
        UUID batch = UUID.randomUUID(), k = UUID.randomUUID();
        var items = List.of(itemAt(k, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        try {
            var go = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<MvcResult>> fs = new ArrayList<>();
            for (int i = 0; i < 6; i++) fs.add(pool.submit(() -> { go.await(); return sync(key, s, batch, false, items); }));
            go.countDown();
            for (var f : fs) {
                JsonNode r = body(f.get(60, java.util.concurrent.TimeUnit.SECONDS), 200);
                assertThat(r.get("items").get(0).get("status").asText()).isEqualTo("ACKED");
                assertThat(r.get("items").get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
            }
        } finally { pool.shutdownNow(); }
        assertThat(accepted(s.ticket().getTicketId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", k)).isEqualTo(1);
        assertThat(observations(s.designationId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM offline_sync_batches WHERE batch_id = ?", batch)).isEqualTo(1);
    }

    @Test
    void aResponseLostAfterCommitIsRecoveredWithoutDuplicationAndTheRecordLinkIsScopedToTheSameDevice() throws Exception {
        Scene s = scene(2);
        String key = s.device().plaintextApiKey();
        // The online request committed entry #1, but its response did not reach the scanner.
        UUID k = UUID.randomUUID();
        JsonNode committed = body(mvc.perform(post("/api/checkin").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("idempotencyKey", k.toString(), "qrPayload", s.ticket().getQrPayload(),
                        "clientCheckinAt", AT.toString())))).andReturn(), 200);
        assertThat(committed.get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(committed.get("entryNo").asInt()).isEqualTo(1);
        JsonNode r = body(sync(key, s, UUID.randomUUID(), false, List.of(itemAt(k, 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT))), 200);
        assertThat(r.get("items").get(0).get("outcome").asText()).isEqualTo("ACCEPTED");
        assertThat(accepted(s.ticket().getTicketId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", k)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT checkin_record_id FROM offline_observations WHERE idempotency_key = ?", Long.class, k))
                .isEqualTo(jdbc.queryForObject("SELECT id FROM checkin_records WHERE idempotency_key = ?", Long.class, k));
        var nextVisit = submitCheckin.submitCheckin(new com.ticketing.checkin.application.port.SubmitCheckinCommand(
                key, s.ticket().getQrPayload(), UUID.randomUUID(), AT.plusSeconds(10)));
        assertThat(nextVisit.getOutcome().name()).isEqualTo("ACCEPTED");
        assertThat(nextVisit.getEntryNo()).isEqualTo(2);
        assertThat(accepted(s.ticket().getTicketId())).isEqualTo(2);

        // another device's record under the same key is never linked: identity conflict, nothing stored
        Scene other = scene(1);
        UUID k2 = UUID.randomUUID();
        submitCheckin.submitCheckin(new com.ticketing.checkin.application.port.SubmitCheckinCommand(other.device().plaintextApiKey(), other.ticket().getQrPayload(), k2, AT));
        JsonNode c = body(sync(key, s, UUID.randomUUID(), false, List.of(itemAt(k2, 2, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT))), 200);
        assertThat(c.get("items").get(0).get("status").asText()).isEqualTo("REJECTED");
        assertThat(count("SELECT count(*) FROM offline_observations WHERE idempotency_key = ?", k2)).isZero();
    }

    @Test
    void anOfflineObservationLinksOnlyToItsOwnAdmissionRecord() throws Exception {
        Scene s = scene(2);
        JsonNode r = body(sync(s.device().plaintextApiKey(), s, UUID.randomUUID(), false, List.of(
                itemAt(UUID.randomUUID(), 1, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT),
                itemAt(UUID.randomUUID(), 2, "ADMISSION", "PROVISIONAL_ADMIT", s.ticket().getQrPayload(), AT.plusSeconds(5)))), 200);
        assertThat(r.get("items")).extracting(n -> n.get("outcome").asText()).containsExactly("ACCEPTED", "ACCEPTED");
        assertThat(count("SELECT count(DISTINCT o.checkin_record_id) FROM offline_observations o JOIN checkin_records c ON c.id = o.checkin_record_id "
                + "WHERE o.designation_id = ? AND c.idempotency_key = o.idempotency_key AND c.device_id = o.device_id AND c.event_id = o.event_id", s.designationId())).isEqualTo(2);
    }

    @Test
    void anAuthorityCannotBeActivatedOrDesignatedTwiceThroughTheApi() throws Exception {
        Scene s = scene(1);
        assertThat(mvc.perform(post("/api/checkin/offline/designations/" + s.designationId() + "/activate").with(admin())).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/checkin/offline/designations").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("eventId", s.eventId().toString(), "deviceId", s.device().device().getDeviceId().toString())))).andReturn().getResponse().getStatus()).isEqualTo(409);
        List<Object> unused = new ArrayList<>();
        assertThat(unused).isEmpty();
    }
}
