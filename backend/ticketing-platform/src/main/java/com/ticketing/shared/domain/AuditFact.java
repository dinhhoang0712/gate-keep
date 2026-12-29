package com.ticketing.shared.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One audit fact to record. The recorder adds the event id (unless {@code eventId} is a deterministic transition id), source sequence,
 * timestamp, correlation id and fingerprint. {@code scopeEventId} is the business event the fact belongs to (nullable).
 * Payload values must be string, integer, boolean or null; null-valued entries are dropped by the builder.
 */
public record AuditFact(String action, String outcome, String reasonCode, AuditActor actor, String resourceType, String resourceId,
                        UUID scopeEventId, Map<String, Object> before, Map<String, Object> after, Map<String, Object> metadata) {

    public static Builder of(String action, String outcome, AuditActor actor, String resourceType, Object resourceId) {
        return new Builder(action, outcome, actor, resourceType, resourceId == null ? null : resourceId.toString());
    }

    public static Builder success(String action, AuditActor actor, String resourceType, Object resourceId) {
        return of(action, "SUCCESS", actor, resourceType, resourceId);
    }

    public static final class Builder {
        private final String action;
        private final String outcome;
        private final AuditActor actor;
        private final String resourceType;
        private final String resourceId;
        private String reasonCode;
        private UUID scopeEventId;
        private Map<String, Object> before;
        private Map<String, Object> after;
        private Map<String, Object> metadata;

        private Builder(String action, String outcome, AuditActor actor, String resourceType, String resourceId) {
            this.action = action;
            this.outcome = outcome;
            this.actor = actor;
            this.resourceType = resourceType;
            this.resourceId = resourceId;
        }

        public Builder reason(String reasonCode) {
            this.reasonCode = reasonCode;
            return this;
        }

        public Builder scope(UUID eventId) {
            this.scopeEventId = eventId;
            return this;
        }

        public Builder before(Object... keyValues) {
            this.before = map(keyValues);
            return this;
        }

        public Builder after(Object... keyValues) {
            this.after = map(keyValues);
            return this;
        }

        public Builder metadata(Object... keyValues) {
            this.metadata = map(keyValues);
            return this;
        }

        public AuditFact build() {
            return new AuditFact(action, outcome, reasonCode, actor, resourceType, resourceId, scopeEventId, before, after, metadata);
        }

        private static Map<String, Object> map(Object... keyValues) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                Object v = keyValues[i + 1];
                if (v != null) {
                    m.put((String) keyValues[i], v instanceof Enum<?> e ? e.name() : v instanceof UUID u ? u.toString() : v);
                }
            }
            return m;
        }
    }
}
