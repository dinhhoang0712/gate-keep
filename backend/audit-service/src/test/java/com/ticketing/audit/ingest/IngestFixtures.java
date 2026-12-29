package com.ticketing.audit.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.contract.EnvelopeVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Builds contract-valid, correctly fingerprinted envelopes from the approved QA fixtures with a chosen event id and source sequence. */
public final class IngestFixtures {
    private static final ObjectMapper JSON = new ObjectMapper();

    private IngestFixtures() {
    }

    public static String role(UUID eventId, long seq) throws Exception {
        return build("role-changed.json", eventId, seq, null);
    }

    public static String device(UUID eventId, long seq) throws Exception {
        return build("device-revoked.json", eventId, seq, null);
    }

    @SuppressWarnings("unchecked")
    public static String build(String fixture, UUID eventId, long seq, java.util.function.Consumer<Map<String, Object>> tweak) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>(JSON.readValue(
                Files.readString(Path.of("..", "..", "docs", "qa", "centralized-audit", "fixtures", "valid", fixture)), Map.class));
        m.put("eventId", eventId.toString());
        m.put("sourceSeq", seq);
        if (tweak != null) {
            tweak.accept(m);
        }
        m.put("fingerprint", "0".repeat(64));
        String fp = EnvelopeVerifier.fingerprintOf(JSON.writeValueAsString(m));
        m.put("fingerprint", fp);
        return JSON.writeValueAsString(m);
    }
}
