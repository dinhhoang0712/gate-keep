package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** WP12-03: valid/invalid JSON fixtures, schema copy integrity, allowlisting, secret exclusion and size limits. */
class EnvelopeFixturesTest {
    private static final Map<String, String> EXPECTED_CODE = Map.ofEntries(
            Map.entry("absent-nullable-field.json", "ABSENT_FIELD"),
            Map.entry("bad-outcome.json", "INVALID_SCHEMA"),
            Map.entry("fingerprint-mismatch.json", "FINGERPRINT_MISMATCH"),
            Map.entry("float-in-metadata.json", "NUMBER_NOT_INTEGER"),
            Map.entry("missing-event-id.json", "ABSENT_FIELD"),
            Map.entry("nested-object-in-metadata.json", "INVALID_SCHEMA"),
            Map.entry("provisional-marked-success.json", "INVALID_SCHEMA"),
            Map.entry("secret-key-in-metadata.json", "FORBIDDEN_FIELD"),
            Map.entry("timestamp-microseconds.json", "TIMESTAMP_NOT_CANONICAL"),
            Map.entry("timestamp-no-millis.json", "TIMESTAMP_NOT_CANONICAL"),
            Map.entry("timestamp-with-offset.json", "TIMESTAMP_NOT_CANONICAL"),
            Map.entry("token-key-in-after.json", "FORBIDDEN_FIELD"),
            Map.entry("unauthenticated-with-roles.json", "INVALID_SCHEMA"),
            Map.entry("unknown-top-level-field.json", "INVALID_SCHEMA"),
            Map.entry("unsafe-integer-in-metadata.json", "NUMBER_OUT_OF_RANGE"));

    private final EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);

    @Test
    void theBundledSchemaIsByteIdenticalToTheSharedQaSchema() throws Exception {
        byte[] shared = Files.readAllBytes(ContractFixtures.schema());
        byte[] bundled = getClass().getResourceAsStream("/contract/audit-event-schema.json").readAllBytes();
        assertThat(bundled).isEqualTo(shared);
    }

    @Test
    void thereAre6ValidAnd15InvalidFixtures() throws Exception {
        assertThat(ContractFixtures.fixtures("valid")).hasSize(6);
        assertThat(ContractFixtures.fixtures("invalid")).hasSize(15);
        assertThat(EXPECTED_CODE).hasSize(15);
    }

    @TestFactory
    List<DynamicTest> validFixturesAreAcceptedWithTheirDeclaredFingerprint() throws Exception {
        List<DynamicTest> t = new ArrayList<>();
        for (Path p : ContractFixtures.fixtures("valid")) {
            t.add(DynamicTest.dynamicTest(p.getFileName().toString(), () -> {
                String json = Files.readString(p);
                EnvelopeVerifier.Verified v = verifier.verify(json);
                assertThat(v.fingerprint()).isEqualTo(new ObjectMapper().readTree(json).get("fingerprint").asText());
            }));
        }
        return t;
    }

    @TestFactory
    List<DynamicTest> invalidFixturesAreRejectedForTheExpectedReason() throws Exception {
        List<DynamicTest> t = new ArrayList<>();
        for (Path p : ContractFixtures.fixtures("invalid")) {
            String name = p.getFileName().toString();
            t.add(DynamicTest.dynamicTest(name, () -> assertThatThrownBy(() -> verifier.verify(eventOf(p)))
                    .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo(EXPECTED_CODE.get(name)))));
        }
        return t;
    }

    /** Invalid fixtures wrap the envelope as {"_note","_semantic","event"}; the envelope text itself is what the verifier receives. */
    private static String eventOf(Path p) throws Exception {
        ObjectMapper m = new ObjectMapper();
        return m.writeValueAsString(m.readTree(Files.readString(p)).get("event"));
    }

    @Test
    void anOversizedEnvelopeIsRejectedBeforeParsing() {
        EnvelopeVerifier small = EnvelopeVerifier.defaultVerifier(64);
        assertThatThrownBy(() -> small.verify("{\"a\":\"" + "x".repeat(100) + "\"}"))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("INPUT_TOO_LARGE"));
        assertThatThrownBy(() -> small.verify(("{\"a\":\"" + "x".repeat(100) + "\"}").getBytes()))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("INPUT_TOO_LARGE"));
    }

    @Test
    void malformedUtf8AndExcessiveDepthAreRejected() {
        assertThatThrownBy(() -> StrictJsonParser.parse(new byte[] {'{', '"', 'a', '"', ':', '"', (byte) 0xC3, (byte) 0x28, '"', '}'}, 1024))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("INVALID_UTF8"));
        String deep = "[".repeat(12) + "]".repeat(12);
        assertThatThrownBy(() -> StrictJsonParser.parse(deep))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("DEPTH"));
    }

    @Test
    void anActionWithoutAnAllowlistEntryAndAnUnlistedKeyAreRejected() throws Exception {
        String valid = Files.readString(ContractFixtures.fixtures("valid").get(0));
        JsonNode node = new ObjectMapper().readTree(valid);
        String action = node.get("action").asText();
        String renamed = valid.replace("\"" + action + "\"", "\"UNLISTED_ACTION\"");
        assertThatThrownBy(() -> verifier.verify(renamed))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isIn("ACTION_NOT_ALLOWLISTED", "FINGERPRINT_MISMATCH"));
        // an allowlist miss must win over the fingerprint check: re-fingerprint the renamed envelope and expect the allowlist code
        Object parsed = StrictJsonParser.parse(renamed);
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) parsed;
        m.remove("fingerprint");
        m.put("fingerprint", CanonicalJson.sha256Hex(CanonicalJson.canonicalize(m)));
        // fingerprint was computed over the map WITH the stale member removed -> recompute exactly as the verifier does
        m.remove("fingerprint");
        String fp = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(m));
        m.put("fingerprint", fp);
        String reserialised = CanonicalJson.canonicalize(m);
        assertThatThrownBy(() -> verifier.verify(reserialised))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("ACTION_NOT_ALLOWLISTED"));
    }

    @Test
    void nullAndUnicodeAreHandledExactly() {
        assertThat(CanonicalJson.canonicalize(StrictJsonParser.parse("{\"b\":null,\"a\":\"\\u00e9\\u0001\\ud83d\\ude00\"}")))
                .isEqualTo("{\"a\":\"é\\u0001\uD83D\uDE00\",\"b\":null}");
        assertThatThrownBy(() -> StrictJsonParser.parse("{\"a\":\"\\ud800\"}"))
                .isInstanceOfSatisfying(ContractException.class, e -> assertThat(e.code()).isEqualTo("LONE_SURROGATE"));
    }
}
