package com.ticketing.audit.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.audit.persistence.AuditEventRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * D-A12 self-audit: sensitive access to audit data (event detail, correlation trace, replay, export) is itself an audit event stored in
 * audit_events (source 'audit-service'). It is written through the SAME contract validation (catalog, allowlist, fingerprint) and the SAME
 * append-only insert as every other event. The caller must record BEFORE it returns data or performs the action, and must fail closed if this
 * throws: an unrecorded sensitive access is not allowed to succeed. Recording is not itself audited (no recursion); list searches are metrics only.
 */
@Component
public class SelfAuditRecorder {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();

    public static final String READ = "AUDIT_SENSITIVE_READ";
    public static final String REPLAY = "AUDIT_REPLAY_REQUESTED";
    public static final String EXPORT = "AUDIT_EXPORT_CREATED";

    private final AuditEventRepository events;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);

    public SelfAuditRecorder(AuditEventRepository events, JdbcTemplate jdbc, Clock clock) {
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public static String resourceTypeOf(String action) {
        return switch (action) {
            case READ -> "AUDIT_QUERY";
            case REPLAY -> "AUDIT_REPLAY";
            case EXPORT -> "AUDIT_EXPORT";
            default -> throw new IllegalArgumentException("not a self-audit action");
        };
    }

    /** @param resourceId the target (event id / correlation id) or a fresh id for replay and export; null when unknown */
    public UUID record(String action, String outcome, String reasonCode, CurrentAuthority actor, String resourceId) {
        return record(action, outcome, reasonCode, actor, resourceId, null);
    }

    /**
     * @param metadata bounded allowlisted facts (counts, a closed vocabulary): never filter VALUES, ids typed by the caller, payloads or free text;
     *                 null when there is nothing to add
     */
    public UUID record(String action, String outcome, String reasonCode, CurrentAuthority actor, String resourceId, Map<String, Object> metadata) {
        UUID id = UUID.randomUUID();
        try {
            Map<String, Object> actorMap = new LinkedHashMap<>();
            actorMap.put("type", "USER");
            actorMap.put("id", actor.userId() == null ? null : actor.userId().toString());
            actorMap.put("authorizedRoles", actor.roles() == null ? List.of() : actor.roles().stream().sorted().toList());
            actorMap.put("roleSource", "SERVER_RESOLVED");
            Map<String, Object> resource = new LinkedHashMap<>();
            resource.put("type", resourceTypeOf(action));
            resource.put("id", resourceId);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("eventId", id.toString());
            m.put("schemaVersion", "1.0");
            m.put("sourceService", "audit-service");
            m.put("sourceSeq", jdbc.queryForObject("SELECT nextval('audit_self_event_seq')", Long.class));
            m.put("domain", "AUDIT");
            m.put("actor", actorMap);
            m.put("action", action);
            m.put("resource", resource);
            Map<String, Object> scope = new LinkedHashMap<>();
            scope.put("eventId", null);
            m.put("scope", scope);
            m.put("outcome", outcome);
            m.put("reasonCode", reasonCode);
            m.put("occurredAt", TS.format(clock.instant()));
            m.put("clientObservedAt", null);
            m.put("correlationId", null);
            m.put("causationId", null);
            m.put("requestId", null);
            m.put("before", null);
            m.put("after", null);
            m.put("metadata", metadata == null || metadata.isEmpty() ? null : new LinkedHashMap<>(metadata));
            m.put("fingerprint", "0".repeat(64));
            m.put("fingerprint", EnvelopeVerifier.fingerprintOf(JSON.writeValueAsString(m)));
            var verified = verifier.verify(JSON.writeValueAsString(m));
            if (events.insertIfAbsent(verified, null, null, null) != AuditEventRepository.Result.INSERTED) {
                throw new IllegalStateException("self audit event not inserted");
            }
            return id;
        } catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new SelfAuditUnavailableException(e);
        }
    }

    /** The sensitive access must not proceed: its audit event could not be stored. */
    public static class SelfAuditUnavailableException extends RuntimeException {
        public SelfAuditUnavailableException(Throwable cause) {
            super("self audit unavailable", cause, false, false);
        }
    }
}
