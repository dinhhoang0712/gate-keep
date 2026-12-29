package com.ticketing.audit.query;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only queries over the central store. Every value is a bound parameter; the SQL text is assembled only from fixed fragments. Searches use
 * keyset pagination on (occurred_at, event_id) and a statement timeout; nothing here writes.
 */
@Repository
public class AuditQueryRepository {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final java.util.regex.Pattern SENSITIVE_KEY = java.util.regex.Pattern.compile("(?i).*(password|secret|token|credential|authorization|api[-_]?key|cookie).*");

    private static final String SUMMARY_COLUMNS = "event_id, occurred_at, source_service, domain, action, outcome, reason_code, actor_type, actor_id, actor_roles, "
            + "resource_type, resource_id, scope_event_id, correlation_id, request_id, fingerprint, origin";

    private final JdbcTemplate search;
    private final JdbcTemplate export;

    public AuditQueryRepository(DataSource ds, AuditQueryProperties props) {
        this.search = new JdbcTemplate(ds);
        this.search.setQueryTimeout(props.getSearchTimeoutSeconds());
        this.export = new JdbcTemplate(ds);
        this.export.setQueryTimeout(props.getExportTimeoutSeconds());
    }

    public static String ts(Instant i) {
        return i == null ? null : TS.format(i);
    }

    private static Timestamp t(Instant i) {
        return Timestamp.from(i);
    }

    /** Newest-first page (or oldest-first for export) of event summaries; fetches {@code limit} rows (callers pass limit+1 to detect another page). */
    public List<Map<String, Object>> search(EventFilter f, Cursor after, int limit, boolean newestFirst, boolean export) {
        StringBuilder sql = new StringBuilder("SELECT " + SUMMARY_COLUMNS + " FROM audit_events WHERE true");
        List<Object> args = new ArrayList<>();
        if (f.from() != null) { sql.append(" AND occurred_at >= ?"); args.add(t(f.from())); }
        if (f.to() != null) { sql.append(" AND occurred_at < ?"); args.add(t(f.to())); }
        if (f.domain() != null) { sql.append(" AND domain = ?"); args.add(f.domain()); }
        if (f.action() != null) { sql.append(" AND action = ?"); args.add(f.action()); }
        if (f.outcome() != null) { sql.append(" AND outcome = ?"); args.add(f.outcome()); }
        if (f.actorId() != null) { sql.append(" AND actor_id = ?"); args.add(f.actorId()); }
        if (f.resourceType() != null) { sql.append(" AND resource_type = ?"); args.add(f.resourceType()); }
        if (f.resourceId() != null) { sql.append(" AND resource_id = ?"); args.add(f.resourceId()); }
        if (f.scopeEventId() != null) { sql.append(" AND scope_event_id = ?"); args.add(f.scopeEventId()); }
        if (f.correlationId() != null) { sql.append(" AND correlation_id = ?"); args.add(f.correlationId()); }
        if (f.sourceService() != null) { sql.append(" AND source_service = ?"); args.add(f.sourceService()); }
        if (after != null) {
            sql.append(newestFirst ? " AND (occurred_at, event_id) < (?, ?)" : " AND (occurred_at, event_id) > (?, ?)");
            args.add(t(after.at()));
            args.add(after.eventId());
        }
        sql.append(newestFirst ? " ORDER BY occurred_at DESC, event_id DESC" : " ORDER BY occurred_at ASC, event_id ASC").append(" LIMIT ?");
        args.add(limit);
        return (export ? this.export : this.search).query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    }

    private static Map<String, Object> summary(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eventId", rs.getObject("event_id", UUID.class).toString());
        m.put("occurredAt", ts(rs.getTimestamp("occurred_at").toInstant()));
        m.put("occurredAtPrecise", rs.getTimestamp("occurred_at").toInstant().toString());
        m.put("sourceService", rs.getString("source_service"));
        m.put("domain", rs.getString("domain"));
        m.put("action", rs.getString("action"));
        m.put("outcome", rs.getString("outcome"));
        m.put("reasonCode", rs.getString("reason_code"));
        Map<String, Object> actor = new LinkedHashMap<>();
        actor.put("type", rs.getString("actor_type"));
        actor.put("id", rs.getString("actor_id"));
        java.sql.Array roles = rs.getArray("actor_roles");
        actor.put("roles", roles == null ? List.of() : List.of((Object[]) roles.getArray()));
        m.put("actor", actor);
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("type", rs.getString("resource_type"));
        resource.put("id", rs.getString("resource_id"));
        m.put("resource", resource);
        m.put("scopeEventId", rs.getObject("scope_event_id") == null ? null : rs.getObject("scope_event_id").toString());
        m.put("correlationId", rs.getString("correlation_id"));
        m.put("requestId", rs.getString("request_id"));
        m.put("fingerprint", rs.getString("fingerprint").trim());
        m.put("origin", rs.getString("origin"));
        return m;
    }

    /** Cursor of a summary row (the precise timestamp is carried only for keyset use and removed from responses). */
    public static Cursor cursorOf(Map<String, Object> summary) {
        return new Cursor(Instant.parse((String) summary.get("occurredAtPrecise")), UUID.fromString((String) summary.get("eventId")));
    }

    public Map<String, Object> detail(UUID eventId) {
        List<Map<String, Object>> rows = search.query("SELECT " + SUMMARY_COLUMNS + ", source_seq, schema_version, ingested_at, before_state::text AS b, after_state::text AS a, metadata::text AS m FROM audit_events WHERE event_id = ?",
                (rs, i) -> {
                    Map<String, Object> m = summary(rs);
                    m.remove("occurredAtPrecise");
                    m.put("sourceSeq", rs.getObject("source_seq"));
                    m.put("schemaVersion", rs.getString("schema_version"));
                    m.put("ingestedAt", ts(rs.getTimestamp("ingested_at").toInstant()));
                    m.put("before", scrub(rs.getString("b")));
                    m.put("after", scrub(rs.getString("a")));
                    m.put("metadata", scrub(rs.getString("m")));
                    return m;
                }, eventId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Defence in depth: the ingest allowlist already excludes secrets; any key that still looks like one is masked in every response. */
    static Object scrub(String json) {
        if (json == null) {
            return null;
        }
        try {
            return mask(JSON.readValue(json, new TypeReference<Object>() { }));
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Object mask(Object o) {
        if (o instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<String, Object>) map).forEach((k, v) -> out.put(k, SENSITIVE_KEY.matcher(k).matches() ? "[REDACTED]" : mask(v)));
            return out;
        }
        if (o instanceof List<?> l) {
            return l.stream().map(AuditQueryRepository::mask).toList();
        }
        return o;
    }

    // ------------------------------------------------------------------ operational views

    public List<Map<String, Object>> failures(String kind, Boolean resolved, Long beforeId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT failure_id, kind, event_id, source_service, reason_code, incoming_fingerprint, stored_fingerprint, occurrences, received_at, last_seen_at, resolved_at, resolved_by FROM audit_ingestion_failures WHERE true");
        List<Object> args = new ArrayList<>();
        if (kind != null) { sql.append(" AND kind = ?"); args.add(kind); }
        if (resolved != null) { sql.append(resolved ? " AND resolved_at IS NOT NULL" : " AND resolved_at IS NULL"); }
        if (beforeId != null) { sql.append(" AND failure_id < ?"); args.add(beforeId); }
        sql.append(" ORDER BY failure_id DESC LIMIT ?");
        args.add(limit);
        return search.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("failureId", rs.getLong("failure_id"));
            m.put("kind", rs.getString("kind"));
            m.put("eventId", rs.getObject("event_id") == null ? null : rs.getObject("event_id").toString());
            m.put("sourceService", rs.getString("source_service"));
            m.put("reasonCode", rs.getString("reason_code"));
            m.put("incomingFingerprint", trim(rs.getString("incoming_fingerprint")));
            m.put("storedFingerprint", trim(rs.getString("stored_fingerprint")));
            m.put("occurrences", rs.getInt("occurrences"));
            m.put("firstSeenAt", ts(rs.getTimestamp("received_at").toInstant()));
            m.put("lastSeenAt", ts(rs.getTimestamp("last_seen_at").toInstant()));
            m.put("resolvedAt", rs.getTimestamp("resolved_at") == null ? null : ts(rs.getTimestamp("resolved_at").toInstant()));
            m.put("resolvedBy", rs.getString("resolved_by"));
            return m;
        }, args.toArray());
    }

    public List<Map<String, Object>> runs(String source, String status, Instant beforeStarted, UUID beforeRun, int limit) {
        StringBuilder sql = new StringBuilder("SELECT run_id, source_service, status, started_at, finished_at, source_count, matched_count, discrepancy_count FROM audit_reconciliation_runs WHERE true");
        List<Object> args = new ArrayList<>();
        if (source != null) { sql.append(" AND source_service = ?"); args.add(source); }
        if (status != null) { sql.append(" AND status = ?"); args.add(status); }
        if (beforeStarted != null) { sql.append(" AND (started_at, run_id) < (?, ?)"); args.add(t(beforeStarted)); args.add(beforeRun); }
        sql.append(" ORDER BY started_at DESC, run_id DESC LIMIT ?");
        args.add(limit);
        return search.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("runId", rs.getObject("run_id", UUID.class).toString());
            m.put("sourceService", rs.getString("source_service"));
            m.put("status", rs.getString("status"));
            m.put("startedAt", ts(rs.getTimestamp("started_at").toInstant()));
            m.put("startedAtPrecise", rs.getTimestamp("started_at").toInstant().toString());
            m.put("finishedAt", rs.getTimestamp("finished_at") == null ? null : ts(rs.getTimestamp("finished_at").toInstant()));
            m.put("sourceCount", rs.getObject("source_count"));
            m.put("matchedCount", rs.getObject("matched_count"));
            m.put("discrepancyCount", rs.getObject("discrepancy_count"));
            return m;
        }, args.toArray());
    }

    public List<Map<String, Object>> items(String source, String kind, Boolean open, UUID runId, Long beforeId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT item_id, run_id, source_service, event_id, kind, detail, opened_at, closed_at, (SELECT r.status FROM audit_discrepancy_reviews r WHERE r.item_id = i.item_id ORDER BY r.reviewed_at DESC, r.review_id LIMIT 1) AS review_state FROM audit_reconciliation_items i WHERE true");
        List<Object> args = new ArrayList<>();
        if (source != null) { sql.append(" AND source_service = ?"); args.add(source); }
        if (kind != null) { sql.append(" AND kind = ?"); args.add(kind); }
        if (open != null) { sql.append(open ? " AND closed_at IS NULL" : " AND closed_at IS NOT NULL"); }
        if (runId != null) { sql.append(" AND run_id = ?"); args.add(runId); }
        if (beforeId != null) { sql.append(" AND item_id < ?"); args.add(beforeId); }
        sql.append(" ORDER BY item_id DESC LIMIT ?");
        args.add(limit);
        return search.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("itemId", rs.getLong("item_id"));
            m.put("runId", rs.getObject("run_id", UUID.class).toString());
            m.put("sourceService", rs.getString("source_service"));
            m.put("eventId", rs.getObject("event_id") == null ? null : rs.getObject("event_id").toString());
            m.put("kind", rs.getString("kind"));
            m.put("detail", rs.getString("detail"));
            m.put("openedAt", ts(rs.getTimestamp("opened_at").toInstant()));
            m.put("closedAt", rs.getTimestamp("closed_at") == null ? null : ts(rs.getTimestamp("closed_at").toInstant()));
            m.put("reviewState", rs.getString("review_state")); // NONE-yet when null: a review never changes the item
            return m;
        }, args.toArray());
    }

    /** Per-source freshness. Deliberately NOT a completeness proof: see AuditQueryController.status. */
    public List<Map<String, Object>> freshness() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String source : List.of("identity-service", "ticketing-platform", "audit-service")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sourceService", source);
            List<Map<String, Object>> newest = search.query("SELECT occurred_at, ingested_at FROM audit_events WHERE source_service = ? ORDER BY occurred_at DESC, event_id DESC LIMIT 1",
                    (rs, i) -> {
                        Map<String, Object> n = new LinkedHashMap<>();
                        n.put("occurredAt", ts(rs.getTimestamp(1).toInstant()));
                        n.put("ingestedAt", ts(rs.getTimestamp(2).toInstant()));
                        return n;
                    }, source);
            m.put("newestEvent", newest.isEmpty() ? null : newest.get(0));
            List<Map<String, Object>> cp = search.query("SELECT last_complete_run_id, last_complete_started_at, source_event_count, central_event_count, open_discrepancies, updated_at FROM audit_source_checkpoints WHERE source_service = ?",
                    (rs, i) -> {
                        Map<String, Object> c = new LinkedHashMap<>();
                        c.put("lastCompleteRunId", rs.getObject(1) == null ? null : rs.getObject(1).toString());
                        c.put("lastCompleteStartedAt", rs.getTimestamp(2) == null ? null : ts(rs.getTimestamp(2).toInstant()));
                        c.put("sourceEventCount", rs.getObject(3));
                        c.put("centralEventCount", rs.getObject(4));
                        c.put("openDiscrepanciesAtThatRun", rs.getObject(5));
                        c.put("updatedAt", ts(rs.getTimestamp(6).toInstant()));
                        return c;
                    }, source);
            m.put("checkpoint", cp.isEmpty() ? null : cp.get(0));
            List<Map<String, Object>> latest = runs(source, null, null, null, 1);
            m.put("latestRun", latest.isEmpty() ? null : stripPrecise(latest.get(0)));
            Map<String, Object> open = new LinkedHashMap<>();
            search.query("SELECT kind, count(*) FROM audit_reconciliation_items WHERE source_service = ? AND closed_at IS NULL GROUP BY kind ORDER BY kind", rs -> {
                open.put(rs.getString(1), rs.getLong(2));
            }, source);
            m.put("openItemsByKind", open);
            out.add(m);
        }
        return out;
    }

    public long openFailures() {
        return search.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE resolved_at IS NULL", Long.class);
    }

    private static Map<String, Object> stripPrecise(Map<String, Object> m) {
        m.remove("startedAtPrecise");
        return m;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }
}
