package com.ticketing.shared.domain;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Deterministic event ids for facts that are a unique state transition (doc 27 section 7): a retry, a replay or a second code path
 * produces the same id and therefore cannot create a second permanent record. JDK name-based (v3) UUIDs, no new dependency.
 */
public final class AuditIds {
    private AuditIds() {
    }

    public static UUID transition(String resourceType, Object resourceId, String transition) {
        return UUID.nameUUIDFromBytes(("ticketing-platform|" + resourceType + "|" + resourceId + "|" + transition).getBytes(StandardCharsets.UTF_8));
    }
}
