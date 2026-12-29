package com.ticketing.identity.audit;

import java.util.LinkedHashMap;
import java.util.Map;

/** One audit fact to be recorded; the recorder adds identity, sequence, timestamps, correlation and fingerprint. */
public record AuditFact(String action, String outcome, String reasonCode, AuditActor actor, String resourceType, String resourceId,
                        Map<String, Object> before, Map<String, Object> after, Map<String, Object> metadata) {

    public static Builder of(String action, String outcome, AuditActor actor, String resourceType, String resourceId) {
        return new Builder(action, outcome, actor, resourceType, resourceId);
    }

    public static final class Builder {
        private final String action;
        private final String outcome;
        private final AuditActor actor;
        private final String resourceType;
        private final String resourceId;
        private String reasonCode;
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

        public Builder before(Object... kv) {
            this.before = map(kv);
            return this;
        }

        public Builder after(Object... kv) {
            this.after = map(kv);
            return this;
        }

        public Builder metadata(Object... kv) {
            this.metadata = map(kv);
            return this;
        }

        public AuditFact build() {
            return new AuditFact(action, outcome, reasonCode, actor, resourceType, resourceId, before, after, metadata);
        }

        private static Map<String, Object> map(Object... kv) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (int i = 0; i < kv.length; i += 2) {
                if (kv[i + 1] != null) {
                    m.put((String) kv[i], kv[i + 1]);
                }
            }
            return m;
        }
    }
}
