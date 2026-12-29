package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consumer-side verification of one audit envelope (WP12-03). Order: input size -> strict parse -> object -> all 20 members present ->
 * canonical timestamps -> JSON schema -> payload allowlist -> declared fingerprint equals the recomputed fingerprint.
 * Fingerprinting is an integrity/idempotency aid only; it is NOT producer authentication (doc 29).
 */
public final class EnvelopeVerifier {
    public static final List<String> REQUIRED_MEMBERS = List.of("eventId", "schemaVersion", "sourceService", "sourceSeq", "domain", "actor",
            "action", "resource", "scope", "outcome", "reasonCode", "occurredAt", "clientObservedAt", "correlationId", "causationId",
            "requestId", "before", "after", "metadata", "fingerprint");

    private final JsonSchemaSubset schema;
    private final PayloadAllowlist allowlist;
    private final int maxBytes;
    private final AuditCatalog catalog;

    public record Verified(Map<String, Object> envelope, String canonicalWithoutFingerprint, String fingerprint) {
    }

    public EnvelopeVerifier(JsonSchemaSubset schema, PayloadAllowlist allowlist, int maxBytes) {
        this.schema = schema;
        this.allowlist = allowlist;
        this.maxBytes = maxBytes;
        this.catalog = null;
    }

    private EnvelopeVerifier(JsonSchemaSubset schema, PayloadAllowlist allowlist, int maxBytes, AuditCatalog catalog) {
        this.schema = schema;
        this.allowlist = allowlist;
        this.maxBytes = maxBytes;
        this.catalog = catalog;
    }

    public static EnvelopeVerifier defaultVerifier(int maxBytes) {
        try (InputStream in = EnvelopeVerifier.class.getResourceAsStream("/contract/audit-event-schema.json")) {
            if (in == null) {
                throw new IllegalStateException("Missing /contract/audit-event-schema.json");
            }
            JsonNode node = new ObjectMapper().readTree(in);
            PayloadAllowlist allowlist = PayloadAllowlist.fromClasspath("/contract/payload-allowlist.json");
            return new EnvelopeVerifier(new JsonSchemaSubset(node), allowlist, maxBytes, AuditCatalog.defaultCatalog());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load the audit envelope schema", e);
        }
    }

    public Verified verify(byte[] utf8) {
        return verifyParsed(StrictJsonParser.parse(utf8, maxBytes));
    }

    public Verified verify(String json) {
        if (json != null && json.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            throw new ContractException("INPUT_TOO_LARGE");
        }
        return verifyParsed(StrictJsonParser.parse(json));
    }

    /** Fingerprint of an envelope text exactly as the reference implementations do (vectors V-30..V-34): no schema, no allowlist. */
    public static String fingerprintOf(String json) {
        return fingerprintOfParsed(requireStructure(StrictJsonParser.parse(json)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireStructure(Object parsed) {
        if (!(parsed instanceof Map)) {
            throw new ContractException("NOT_OBJECT");
        }
        Map<String, Object> m = (Map<String, Object>) parsed;
        for (String k : REQUIRED_MEMBERS) {
            if (!m.containsKey(k)) {
                throw new ContractException("ABSENT_FIELD");
            }
        }
        for (String k : new String[] {"occurredAt", "clientObservedAt"}) {
            Object t = m.get(k);
            if (t != JsonNull.INSTANCE && !(t instanceof String s && CanonicalTimestamp.isCanonical(s))) {
                throw new ContractException("TIMESTAMP_NOT_CANONICAL");
            }
        }
        return m;
    }

    private static String canonicalWithoutFingerprint(Map<String, Object> m) {
        Map<String, Object> w = new LinkedHashMap<>(m);
        w.remove("fingerprint");
        return CanonicalJson.canonicalize(w);
    }

    private static String fingerprintOfParsed(Map<String, Object> m) {
        return CanonicalJson.sha256Hex(canonicalWithoutFingerprint(m));
    }

    private Verified verifyParsed(Object parsed) {
        Map<String, Object> m = requireStructure(parsed);
        List<String> errors = schema.validate(m);
        if (!errors.isEmpty()) {
            boolean forbidden = errors.stream().anyMatch(e -> e.endsWith(":propertyNames") && (e.startsWith("/metadata") || e.startsWith("/before") || e.startsWith("/after")));
            throw new ContractException(forbidden ? "FORBIDDEN_FIELD" : "INVALID_SCHEMA");
        }
        String violation = allowlist.violation((String) m.get("action"), m);
        if (violation != null) {
            throw new ContractException(violation);
        }
        if (catalog != null) {
            String catalogViolation = catalog.violation((String) m.get("action"), (String) m.get("outcome"), (String) m.get("sourceService"));
            if (catalogViolation != null) {
                throw new ContractException(catalogViolation);
            }
        }
        String canonical = canonicalWithoutFingerprint(m);
        String computed = CanonicalJson.sha256Hex(canonical);
        if (!computed.equals(m.get("fingerprint"))) {
            throw new ContractException("FINGERPRINT_MISMATCH");
        }
        return new Verified(m, canonical, computed);
    }
}
