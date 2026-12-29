package com.ticketing.audit.contract;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * BATCH-12B / WP12-12 shared vocabulary of the historical audit import. Pure and dependency-free: the per-service importers (which own their
 * tables) use it so that ids, markers and the manifest look identical in every source.
 * <ul>
 *   <li>The import writes into the SOURCE ledger of the service that owns the legacy table, so delivery, reconciliation and replay work
 *       exactly as for live events; this class never talks to a database.</li>
 *   <li>Where the live path already derives a deterministic id for the same fact, the importer reuses that id (a second insert is a no-op).
 *       Otherwise {@link #eventId} derives one from the legacy record identity.</li>
 *   <li>An actor that cannot be proven is stated explicitly ({@link #ACTOR_UNKNOWN_LEGACY}), never invented.</li>
 * </ul>
 */
public final class HistoricalImport {
    /** Metadata marker carried by every imported event: which importer revision wrote it. */
    public static final String MARKER = "HISTORICAL_V1";
    public static final String ACTOR_UNKNOWN_LEGACY = "UNKNOWN_LEGACY_ACTOR";
    public static final String ACTOR_RECORDED_ID = "RECORDED_IDENTIFIER";
    public static final String ACTOR_SYSTEM_BY_POLICY = "SYSTEM_BY_POLICY";
    public static final String ACTOR_DEVICE_RECORDED = "DEVICE_RECORDED";
    public static final String ACTOR_UNAUTHENTICATED_BY_OUTCOME = "UNAUTHENTICATED_BY_OUTCOME";

    private HistoricalImport() {
    }

    /** What happened to one candidate. */
    public enum Result { INSERTED, WOULD_INSERT, ALREADY_PRESENT, CONFLICT }

    /** Deterministic id for a legacy record that has no live-path id. Name-based (JDK v3), so no new dependency. */
    /** The legacy tables each service's trusted importer reads; nothing else may carry the historical marker. */
    private static final java.util.Map<String, java.util.Set<String>> TRUSTED_LEGACY_SOURCES = java.util.Map.of(
            "identity-service", java.util.Set.of("admin_user_audit", "security_event"),
            "ticketing-platform", java.util.Set.of("checkin_records", "payment_dispositions", "checkin_devices"));

    /**
     * A metadata block may classify an event as imported only when it carries the exact marker, a legacy identity, and a legacy source that
     * the claimed source service's own importer reads. Anything else that mentions the marker is untrusted and must be refused, not stored as LIVE.
     */
    public static boolean isTrustedImport(String sourceService, java.util.Map<?, ?> metadata) {
        return metadata != null && MARKER.equals(metadata.get("historical_import")) && metadata.get("legacy_id") != null
                && metadata.get("legacy_source") instanceof String src && TRUSTED_LEGACY_SOURCES.getOrDefault(sourceService, java.util.Set.of()).contains(src);
    }

    public static boolean claimsImport(java.util.Map<?, ?> metadata) {
        return metadata != null && metadata.get("historical_import") != null;
    }

    public static UUID eventId(String sourceService, String legacySource, Object legacyId) {
        return UUID.nameUUIDFromBytes(("historical|" + sourceService + "|" + legacySource + "|" + legacyId).getBytes(StandardCharsets.UTF_8));
    }

    /** Collects the dry-run / execution counters of one importer run into a stable, reviewable manifest. */
    public static final class Manifest {
        private final String sourceService;
        private final String mode;
        private final Map<String, Object> parameters = new LinkedHashMap<>();
        private final Map<String, Map<String, Long>> counters = new TreeMap<>();
        private final Map<String, List<String>> eventIds = new TreeMap<>();

        public Manifest(String sourceService, String mode) {
            this.sourceService = sourceService;
            this.mode = mode;
        }

        public Manifest parameter(String key, Object value) {
            // the canonical JSON only knows strings, longs and nulls: parameters are normalised once, here
            parameters.put(key, value instanceof Number n ? (Object) n.longValue() : value == null ? null : String.valueOf(value));
            return this;
        }

        /** @param bucket e.g. scanned, eligible, excluded:UNSUPPORTED_ACTION, INSERTED, ALREADY_PRESENT, CONFLICT */
        public void count(String legacySource, String bucket) {
            counters.computeIfAbsent(legacySource, k -> new TreeMap<>()).merge(bucket, 1L, Long::sum);
        }

        public void eligible(String legacySource, UUID eventId) {
            count(legacySource, "eligible");
            eventIds.computeIfAbsent(legacySource, k -> new ArrayList<>()).add(eventId.toString());
        }

        public long get(String legacySource, String bucket) {
            return counters.getOrDefault(legacySource, Map.of()).getOrDefault(bucket, 0L);
        }

        /** Canonical JSON, with a digest of the sorted eligible event ids per legacy source so two runs can be compared exactly. */
        public String toJson() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("importer", MARKER);
            out.put("sourceService", sourceService);
            out.put("mode", mode);
            out.put("parameters", new LinkedHashMap<>(parameters));
            Map<String, Object> sources = new LinkedHashMap<>();
            for (var e : counters.entrySet()) {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("counts", new LinkedHashMap<String, Object>(e.getValue()));
                List<String> ids = new ArrayList<>(eventIds.getOrDefault(e.getKey(), List.of()));
                Collections.sort(ids);
                s.put("eligibleEventIdsSha256", CanonicalJson.sha256Hex(String.join("\n", ids)));
                sources.put(e.getKey(), s);
            }
            out.put("sources", sources);
            return CanonicalJson.canonicalize(out);
        }
    }
}
