package com.ticketing.shared.infrastructure.audit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WP12-07 read-only source manifest for the central reconciler (doc 28). It exposes, for the audit source ledger of THIS service only,
 * the stable identity of every event ({@code eventId}, {@code fingerprint}) and its delivery state, in {@code eventId} order with keyset
 * pagination (never OFFSET, never MAX(seq)/MAX(timestamp): the central side recomputes the set difference on every run, so a late commit
 * is simply seen by a later run). Each page is its own short READ COMMITTED read-only transaction.
 * <p>
 * Authentication: a dedicated service credential (D-A06) in {@value #HEADER}, compared in constant time; unset or shorter than 32
 * characters means the endpoints are disabled (401). The credential grants these two read-only endpoints and nothing else; it is not a user
 * token and is not accepted anywhere else. The endpoints are internal: they are not routed through the public gateway.
 */
@RestController
@RequestMapping("/internal/audit-source")
public class AuditSourceController {
    static final String HEADER = "X-Audit-Reconciliation-Credential";
    static final int MAX_LIMIT = 1000;

    private final JdbcTemplate jdbc;
    private final String credential;

    public AuditSourceController(JdbcTemplate jdbc, @Value("${audit.reconciliation.source.credential:}") String credential) {
        this.jdbc = jdbc;
        this.credential = credential;
    }

    @GetMapping(value = "/manifest", produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> manifest(@RequestHeader(value = HEADER, required = false) String supplied,
                                        @RequestParam(value = "afterEventId", required = false) UUID afterEventId,
                                        @RequestParam(value = "limit", defaultValue = "1000") int limit) {
        authorize(supplied);
        if (limit < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be >= 1");
        }
        int page = Math.min(limit, MAX_LIMIT);
        List<Map<String, Object>> rows = new ArrayList<>();
        jdbc.query("""
                SELECT s.event_id, s.fingerprint, d.status, d.published_at, s.created_at
                  FROM audit_source_event s LEFT JOIN audit_delivery_state d ON d.event_id = s.event_id
                 WHERE (?::uuid IS NULL OR s.event_id > ?::uuid)
                 ORDER BY s.event_id
                 LIMIT ?""", rs -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("eventId", rs.getObject("event_id", UUID.class).toString());
            m.put("fingerprint", rs.getString("fingerprint").trim());
            m.put("deliveryStatus", rs.getString("status"));
            var published = rs.getTimestamp("published_at");
            m.put("publishedAt", published == null ? null : published.toInstant().toString());
            m.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            rows.add(m);
        }, afterEventId, afterEventId, page + 1);
        boolean more = rows.size() > page;
        List<Map<String, Object>> events = more ? new ArrayList<>(rows.subList(0, page)) : rows;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceService", "ticketing-platform");
        body.put("events", events);
        body.put("nextAfterEventId", more ? events.get(events.size() - 1).get("eventId") : null);
        body.put("generatedAt", Instant.now().toString());
        return body;
    }

    /** The stored envelope exactly as the relay publishes it, or 404. Replay re-ingests THIS document; nothing is re-derived. */
    @GetMapping(value = "/events/{eventId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public ResponseEntity<String> event(@RequestHeader(value = HEADER, required = false) String supplied, @PathVariable("eventId") UUID eventId) {
        authorize(supplied);
        List<String> found = jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE event_id = ?", String.class, eventId);
        if (found.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok(found.get(0));
    }

    private void authorize(String supplied) {
        boolean ok = credential != null && credential.length() >= 32 && supplied != null && !supplied.isBlank()
                && MessageDigest.isEqual(credential.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid service credential");
        }
    }
}
