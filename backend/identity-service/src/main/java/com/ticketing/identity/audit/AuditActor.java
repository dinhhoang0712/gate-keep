package com.ticketing.identity.audit;

import java.util.List;
import java.util.UUID;

/** Who performed the action, as the envelope states it. {@code id} is a stable account id, never an email address. */
public record AuditActor(String type, String id, List<String> roles, String roleSource, String idSource) {

    public static AuditActor user(UUID id, java.util.Collection<String> roles, String idSource) {
        return new AuditActor("USER", id == null ? null : id.toString(), sorted(roles), roles == null ? "NONE" : "SERVER_RESOLVED", idSource);
    }

    /** Automatic policy decisions (lockout, throttle). */
    public static AuditActor system() {
        return new AuditActor("SYSTEM", null, null, "NONE", "SYSTEM");
    }

    /** The caller proved nothing (invalid token, unknown account). */
    public static AuditActor unauthenticated() {
        return new AuditActor("UNAUTHENTICATED", null, null, "NONE", "NONE");
    }

    private static List<String> sorted(java.util.Collection<String> roles) {
        return roles == null ? null : roles.stream().filter(r -> java.util.List.of("ADMIN", "ORGANIZER", "USER").contains(r)).sorted().toList();
    }
}
