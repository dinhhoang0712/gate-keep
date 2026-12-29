package com.ticketing.audit.query;

import com.ticketing.audit.security.SelfAuditRecorder;
import com.ticketing.audit.security.AdminAuthorityFilter;
import com.ticketing.audit.security.CurrentAuthority;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * ADMIN-only audit query API (doc 17). Authorization (current Identity authority, ADMIN) has already been enforced by
 * {@link com.ticketing.audit.security.AdminAuthorityFilter}. Reads are eventually consistent: every list carries {@code asOf} freshness, which is
 * information about the store at query time and explicitly NOT a statement that the store is complete or fully reconciled.
 */
@RestController
@RequestMapping(value = "/api/admin/audit", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuditQueryController {
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");
    private static final Set<String> RUN_STATUS = Set.of("RUNNING", "COMPLETED", "SOURCE_UNAVAILABLE", "FAILED");
    private static final Set<String> ITEM_KINDS = Set.of("NOT_YET_PUBLISHED", "PUBLISHED_NOT_INGESTED", "IN_DLT", "MISSING_IN_CENTRAL", "CONFLICT", "SOURCE_UNAVAILABLE", "ORPHAN_IN_CENTRAL");
    private static final Set<String> FAILURE_KINDS = Set.of("INVALID_SCHEMA", "FORBIDDEN_FIELD", "INTEGRITY_CONFLICT", "SEQ_COLLISION", "SOURCE_MISMATCH", "UNEXPECTED_ERROR", "DESERIALIZATION");

    private final AuditQueryRepository repo;
    private final AuditQueryProperties props;
    private final SelfAuditRecorder selfAudit;
    private final MeterRegistry meters;
    private final Clock clock;

    public AuditQueryController(AuditQueryRepository repo, AuditQueryProperties props, SelfAuditRecorder selfAudit, MeterRegistry meters, Clock clock) {
        this.repo = repo;
        this.props = props;
        this.selfAudit = selfAudit;
        this.meters = meters;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ events

    @GetMapping("/events")
    public Map<String, Object> events(@RequestParam Map<String, String> params) {
        return page(EventFilter.parse(params, props, true), params);
    }

    @GetMapping("/resources/{type}/{id}/timeline")
    public Map<String, Object> resourceTimeline(@PathVariable("type") String type, @PathVariable("id") String id, @RequestParam Map<String, String> params) {
        Map<String, String> p = new LinkedHashMap<>(params);
        p.put("resourceType", type);
        p.put("resourceId", id);
        return page(EventFilter.parse(p, props, true), p);
    }

    @GetMapping("/actors/{id}/timeline")
    public Map<String, Object> actorTimeline(@PathVariable("id") String id, @RequestParam Map<String, String> params) {
        Map<String, String> p = new LinkedHashMap<>(params);
        p.put("actorId", id);
        return page(EventFilter.parse(p, props, true), p);
    }

    private Map<String, Object> page(EventFilter filter, Map<String, String> params) {
        int limit = limit(params.get("limit"));
        Cursor cursor = Cursor.decode(params.get("cursor"));
        List<Map<String, Object>> rows = repo.search(filter, cursor, limit + 1, true, false);
        boolean more = rows.size() > limit;
        List<Map<String, Object>> items = new ArrayList<>(more ? rows.subList(0, limit) : rows);
        String next = more ? AuditQueryRepository.cursorOf(items.get(items.size() - 1)).encode() : null;
        items.forEach(m -> m.remove("occurredAtPrecise"));
        meters.counter("audit_query_total", "endpoint", "events").increment();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("nextCursor", next);
        body.put("asOf", asOf());
        return body;
    }

    /** Detail incl. before/after (masked) is a SENSITIVE READ: the access is recorded BEFORE the data leaves, and fails closed. */
    @GetMapping("/events/{eventId}")
    public Map<String, Object> detail(@PathVariable("eventId") String eventId, HttpServletRequest request) {
        UUID id = uuid(eventId);
        Map<String, Object> d = repo.detail(id);
        if (d == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND");
        }
        recordRead(request, id.toString(), "EVENT", 1);
        d.put("asOf", asOf());
        return d;
    }

    @GetMapping("/correlations/{correlationId}")
    public Map<String, Object> correlation(@PathVariable("correlationId") String correlationId, @RequestParam Map<String, String> params, HttpServletRequest request) {
        if (!SAFE_ID.matcher(correlationId).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
        }
        Map<String, String> p = new LinkedHashMap<>(params);
        p.put("correlationId", correlationId);
        Map<String, Object> body = page(EventFilter.parse(p, props, true), p);
        recordRead(request, correlationId, "CORRELATION", ((List<?>) body.getOrDefault("items", List.of())).size());
        return body;
    }

    private void recordRead(HttpServletRequest request, String target, String kind, int resultCount) {
        CurrentAuthority actor = (CurrentAuthority) request.getAttribute(AdminAuthorityFilter.ACTOR_ATTRIBUTE);
        try {
            selfAudit.record(SelfAuditRecorder.READ, "SUCCESS", null, actor, target, Map.of("target_kind", kind, "result_count", resultCount));
        } catch (RuntimeException e) {
            meters.counter("audit_query_self_audit_failed_total").increment();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SELF_AUDIT_UNAVAILABLE"); // no unrecorded sensitive read
        }
    }

    // ------------------------------------------------------------------ operations: failures, reconciliation, freshness

    @GetMapping("/ingestion-failures")
    public Map<String, Object> failures(@RequestParam Map<String, String> params) {
        only(params, "kind", "resolved", "limit", "cursor");
        String kind = params.get("kind");
        if (kind != null && !FAILURE_KINDS.contains(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
        }
        int limit = limit(params.get("limit"));
        List<Map<String, Object>> rows = repo.failures(kind, bool(params.get("resolved")), longCursor(params.get("cursor")), limit + 1);
        return longPage(rows, limit, "failureId");
    }

    @GetMapping("/reconciliation/status")
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("asOf", asOf());
        body.put("openIngestionFailures", repo.openFailures());
        return body;
    }

    @GetMapping("/reconciliation/runs")
    public Map<String, Object> runs(@RequestParam Map<String, String> params) {
        only(params, "sourceService", "status", "limit", "cursor");
        String source = oneOf(params.get("sourceService"), EventFilter.SOURCES);
        String status = oneOf(params.get("status"), RUN_STATUS);
        int limit = limit(params.get("limit"));
        java.time.Instant at = null;
        UUID run = null;
        if (params.get("cursor") != null) {
            Cursor c = Cursor.decode(params.get("cursor"));
            at = c.at();
            run = c.eventId();
        }
        List<Map<String, Object>> rows = repo.runs(source, status, at, run, limit + 1);
        boolean more = rows.size() > limit;
        List<Map<String, Object>> items = new ArrayList<>(more ? rows.subList(0, limit) : rows);
        String next = more ? new Cursor(java.time.Instant.parse((String) items.get(items.size() - 1).get("startedAtPrecise")),
                UUID.fromString((String) items.get(items.size() - 1).get("runId"))).encode() : null;
        items.forEach(m -> m.remove("startedAtPrecise"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("nextCursor", next);
        return body;
    }

    @GetMapping("/reconciliation/items")
    public Map<String, Object> items(@RequestParam Map<String, String> params) {
        only(params, "sourceService", "kind", "open", "runId", "limit", "cursor");
        String source = oneOf(params.get("sourceService"), EventFilter.SOURCES);
        String kind = oneOf(params.get("kind"), ITEM_KINDS);
        int limit = limit(params.get("limit"));
        List<Map<String, Object>> rows = repo.items(source, kind, bool(params.get("open")), params.get("runId") == null ? null : uuid(params.get("runId")),
                longCursor(params.get("cursor")), limit + 1);
        return longPage(rows, limit, "itemId");
    }

    // ------------------------------------------------------------------ helpers

    /** Freshness at query time. {@code completeness} is always NOT_ASSERTED: only a COMPLETED reconciliation run per source says anything about completeness. */
    Map<String, Object> asOf() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("queriedAt", AuditQueryRepository.ts(clock.instant()));
        m.put("completeness", "NOT_ASSERTED");
        m.put("sources", repo.freshness());
        return m;
    }

    private Map<String, Object> longPage(List<Map<String, Object>> rows, int limit, String idKey) {
        boolean more = rows.size() > limit;
        List<Map<String, Object>> items = more ? rows.subList(0, limit) : rows;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("nextCursor", more ? String.valueOf(items.get(items.size() - 1).get(idKey)) : null);
        return body;
    }

    private int limit(String v) {
        if (v == null) {
            return props.getDefaultLimit();
        }
        try {
            int n = Integer.parseInt(v);
            if (n < 1 || n > props.getMaxLimit()) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LIMIT");
        }
    }

    private static Long longCursor(String v) {
        if (v == null) {
            return null;
        }
        try {
            long n = Long.parseLong(v);
            if (n < 1) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
        }
    }

    private static Boolean bool(String v) {
        if (v == null) {
            return null;
        }
        if (!v.equals("true") && !v.equals("false")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
        }
        return Boolean.valueOf(v);
    }

    private static String oneOf(String v, Set<String> allowed) {
        if (v != null && !allowed.contains(v)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
        }
        return v;
    }

    private static UUID uuid(String v) {
        try {
            return UUID.fromString(v);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID");
        }
    }

    private static void only(Map<String, String> params, String... allowed) {
        Set<String> ok = Set.of(allowed);
        for (String k : params.keySet()) {
            if (!ok.contains(k)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
            }
        }
    }
}
