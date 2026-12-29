package com.ticketing.audit.query;

import com.ticketing.audit.security.SelfAuditRecorder;
import com.ticketing.audit.persistence.LeaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.security.AdminAuthorityFilter;
import com.ticketing.audit.security.CurrentAuthority;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded synchronous export (doc 17, D-A13). A window (from/to) or an anchor is required; more than the row cap is REFUSED (422), never silently
 * truncated. One export per administrator at a time (409). Rows carry identity/summary fields only: no before/after/metadata payloads. CSV cells are
 * neutralized against formula injection. The export is recorded as AUDIT_EXPORT_CREATED BEFORE the first byte is returned; if that record cannot be
 * stored there is no export.
 */
@RestController
@RequestMapping("/api/admin/audit")
public class AuditExportController {
    private static final List<String> COLUMNS = List.of("eventId", "occurredAt", "sourceService", "domain", "action", "outcome", "reasonCode", "actorType",
            "actorId", "actorRoles", "resourceType", "resourceId", "scopeEventId", "correlationId", "requestId", "fingerprint", "origin");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AuditQueryRepository repo;
    private final AuditQueryProperties props;
    private final SelfAuditRecorder selfAudit;
    private final MeterRegistry meters;
    private final LeaseRepository leases;

    public AuditExportController(AuditQueryRepository repo, AuditQueryProperties props, SelfAuditRecorder selfAudit, MeterRegistry meters, LeaseRepository leases) {
        this.leases = leases;
        this.repo = repo;
        this.props = props;
        this.selfAudit = selfAudit;
        this.meters = meters;
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam Map<String, String> params, HttpServletRequest request) throws Exception {
        String format = params.getOrDefault("format", "csv");
        if (!format.equals("csv") && !format.equals("ndjson")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FORMAT");
        }
        if (params.containsKey("limit") || params.containsKey("cursor")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILTER"); // an export is the whole bounded result, not a page
        }
        EventFilter filter = EventFilter.parse(params, props, true);
        CurrentAuthority actor = (CurrentAuthority) request.getAttribute(AdminAuthorityFilter.ACTOR_ATTRIBUTE);
        String who = actor.userId() == null ? "unknown" : actor.userId().toString();
        // one export per administrator at a time, across ALL instances (PostgreSQL lease; released in finally, expires by itself if the instance dies)
        LeaseRepository.Lease lease = leases.tryAcquire("export:" + who, java.time.Duration.ofSeconds(120))
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "EXPORT_ALREADY_RUNNING"));
        try {
            List<Map<String, Object>> rows = repo.search(filter, null, props.getExportMaxRows() + 1, false, true);
            if (rows.size() > props.getExportMaxRows()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EXPORT_TOO_LARGE"); // narrow the window; never a silent partial export
            }
            UUID exportId = UUID.randomUUID();
            try {
                Map<String, Object> meta = new java.util.LinkedHashMap<>();
                meta.put("format", format);
                meta.put("row_count", rows.size());
                meta.put("filter_names", params.keySet().stream().filter(k -> !k.equals("format")).sorted().collect(java.util.stream.Collectors.joining(",")));
                selfAudit.record(SelfAuditRecorder.EXPORT, "SUCCESS", null, actor, exportId.toString(), meta);
            } catch (RuntimeException e) {
                meters.counter("audit_query_self_audit_failed_total").increment();
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SELF_AUDIT_UNAVAILABLE");
            }
            byte[] body = format.equals("csv") ? csv(rows) : ndjson(rows);
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
            meters.counter("audit_export_total", "format", format).increment();
            return ResponseEntity.ok()
                    .contentType(format.equals("csv") ? MediaType.parseMediaType("text/csv;charset=UTF-8") : MediaType.parseMediaType("application/x-ndjson"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-export-" + exportId + "." + format + "\"")
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .header("X-Content-Type-Options", "nosniff")
                    .header("X-Audit-Export-Id", exportId.toString())
                    .header("X-Audit-Export-Count", String.valueOf(rows.size()))
                    .header("X-Audit-Export-Sha256", sha)
                    .body(body);
        } finally {
            leases.release(lease);
        }
    }

    private static String get(Map<String, Object> row, String column) {
        Object v = switch (column) {
            case "actorType" -> ((Map<?, ?>) row.get("actor")).get("type");
            case "actorId" -> ((Map<?, ?>) row.get("actor")).get("id");
            case "actorRoles" -> String.join(",", ((List<?>) ((Map<?, ?>) row.get("actor")).get("roles")).stream().map(String::valueOf).toList());
            case "resourceType" -> ((Map<?, ?>) row.get("resource")).get("type");
            case "resourceId" -> ((Map<?, ?>) row.get("resource")).get("id");
            default -> row.get(column);
        };
        return v == null ? "" : String.valueOf(v);
    }

    static byte[] csv(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", COLUMNS.stream().map(CsvSafety::cell).toList())).append("\r\n");
        for (Map<String, Object> r : rows) {
            sb.append(String.join(",", COLUMNS.stream().map(c -> CsvSafety.cell(get(r, c))).toList())).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] ndjson(List<Map<String, Object>> rows) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> r : rows) {
            r.remove("occurredAtPrecise");
            sb.append(JSON.writeValueAsString(r)).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
