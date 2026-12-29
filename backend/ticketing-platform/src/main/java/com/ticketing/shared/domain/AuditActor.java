package com.ticketing.shared.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Who performed an audited action, as the envelope states it. {@code id} is a stable identifier from trusted infrastructure
 * (account uid, device id) and is never an email address or a client-supplied string. {@code idSource} is informational and is not
 * part of the envelope.
 */
public record AuditActor(String type, String id, List<String> roles, String roleSource, String idSource) {

    private static final List<String> KNOWN_ROLES = List.of("ADMIN", "ORGANIZER", "USER");

    public static AuditActor user(UUID id, Collection<String> roles, String idSource) {
        return new AuditActor("USER", id == null ? null : id.toString(), sorted(roles), roles == null ? "NONE" : "SERVER_RESOLVED", idSource);
    }

    /** A registered check-in device that authenticated with its own key; its roles are not user roles. */
    public static AuditActor device(UUID deviceId) {
        return new AuditActor("DEVICE", deviceId == null ? null : deviceId.toString(), null, "NONE", "DEVICE_REGISTRY");
    }

    /** Scheduled jobs, asynchronous consumers and automatic policy decisions. */
    public static AuditActor system() {
        return new AuditActor("SYSTEM", null, null, "NONE", "SYSTEM");
    }

    /** The caller proved nothing (no or invalid credential, unknown device key). */
    public static AuditActor unauthenticated() {
        return new AuditActor("UNAUTHENTICATED", null, null, "NONE", "NONE");
    }

    private static List<String> sorted(Collection<String> roles) {
        return roles == null ? null : roles.stream().filter(KNOWN_ROLES::contains).distinct().sorted().toList();
    }
}
