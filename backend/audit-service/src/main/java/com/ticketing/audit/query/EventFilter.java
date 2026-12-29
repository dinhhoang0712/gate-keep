package com.ticketing.audit.query;

import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validated search filter. Every value is checked against a closed pattern/enum before it can reach SQL (which is parameterized anyway). */
public record EventFilter(Instant from, Instant to, String domain, String action, String outcome, String actorId, String resourceType,
                          String resourceId, UUID scopeEventId, String correlationId, String sourceService) {
    static final Set<String> DOMAINS = Set.of("IDENTITY", "CATALOG", "PAYMENT", "CHECKIN", "OFFLINE", "AUDIT", "REPORTING");
    static final Set<String> OUTCOMES = Set.of("SUCCESS", "FAILURE", "DENIED", "OBSERVED");
    static final Set<String> SOURCES = Set.of("identity-service", "ticketing-platform", "audit-service");
    static final Pattern ACTION = Pattern.compile("^[A-Z][A-Z0-9_]{2,63}$");
    static final Pattern RESOURCE_TYPE = Pattern.compile("^[A-Z][A-Z0-9_]{1,39}$");
    static final Pattern ACTOR_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");
    static final Pattern RESOURCE_ID = Pattern.compile("^[\\x21-\\x7E]{1,128}$");
    static final Pattern CORRELATION = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");
    static final Set<String> KNOWN_PARAMS = Set.of("from", "to", "domain", "action", "outcome", "actorId", "resourceType", "resourceId", "scopeEventId",
            "correlationId", "sourceService", "limit", "cursor", "format");

    /** True when the filter narrows to one resource/actor/correlation, which lifts the time-window requirement. */
    public boolean anchored() {
        return resourceId != null || actorId != null || correlationId != null;
    }

    public static EventFilter parse(Map<String, String> p, AuditQueryProperties props, boolean requireWindow) {
        for (String k : p.keySet()) {
            if (!KNOWN_PARAMS.contains(k)) {
                throw bad();
            }
        }
        Instant from = instant(p.get("from"));
        Instant to = instant(p.get("to"));
        String domain = oneOf(p.get("domain"), DOMAINS);
        String outcome = oneOf(p.get("outcome"), OUTCOMES);
        String source = oneOf(p.get("sourceService"), SOURCES);
        String action = match(p.get("action"), ACTION);
        String resourceType = match(p.get("resourceType"), RESOURCE_TYPE);
        String resourceId = match(p.get("resourceId"), RESOURCE_ID);
        String actorId = match(p.get("actorId"), ACTOR_ID);
        String correlation = match(p.get("correlationId"), CORRELATION);
        UUID scope = null;
        if (p.get("scopeEventId") != null) {
            try {
                scope = UUID.fromString(p.get("scopeEventId"));
            } catch (IllegalArgumentException e) {
                throw bad();
            }
        }
        if (resourceId != null && resourceType == null) {
            throw bad(); // a resource id is only meaningful with its type (and is what the resource index serves)
        }
        EventFilter f = new EventFilter(from, to, domain, action, outcome, actorId, resourceType, resourceId, scope, correlation, source);
        if (from != null && to != null && !from.isBefore(to)) {
            throw bad();
        }
        if (requireWindow && !f.anchored()) {
            if (from == null || to == null || Duration.between(from, to).compareTo(Duration.ofDays(props.getMaxUnanchoredSpanDays())) > 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "RANGE_REQUIRED");
            }
        }
        return f;
    }

    private static Instant instant(String v) {
        if (v == null) {
            return null;
        }
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException e) {
            throw bad();
        }
    }

    private static String oneOf(String v, Set<String> allowed) {
        if (v == null) {
            return null;
        }
        if (!allowed.contains(v)) {
            throw bad();
        }
        return v;
    }

    private static String match(String v, Pattern p) {
        if (v == null) {
            return null;
        }
        if (!p.matcher(v).matches()) {
            throw bad();
        }
        return v;
    }

    private static ApiException bad() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
    }
}
