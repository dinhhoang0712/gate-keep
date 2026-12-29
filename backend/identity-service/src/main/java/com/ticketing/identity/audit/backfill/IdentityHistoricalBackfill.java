package com.ticketing.identity.audit.backfill;

import com.ticketing.audit.contract.HistoricalImport;
import com.ticketing.audit.contract.HistoricalImport.Result;
import com.ticketing.identity.audit.AuditActor;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * BATCH-12B / WP12-12: imports the verifiable part of Identity's historical audit-like tables into Identity's own source ledger, so the
 * existing relay, Kafka transport, central store, reconciliation and replay carry it exactly like a live event.
 * <ul>
 *   <li>{@code admin_user_audit} (STATUS and ROLES rows) becomes ACCOUNT_STATUS_CHANGED / ROLE_CHANGED. The legacy table stores an e-mail
 *       address, not an account id; the actor is therefore stated as unknown ({@link HistoricalImport#ACTOR_UNKNOWN_LEGACY}) unless
 *       {@code resolveActorByEmail} is explicitly enabled and exactly one account matches.</li>
 *   <li>{@code security_event} ACCOUNT_LOCKOUT / FINAL_ADMIN_PASSWORD_THROTTLE become ACCOUNT_LOCKED / ADMIN_PASSWORD_THROTTLED by the
 *       SYSTEM actor (an automatic policy decision). Other event types are not catalog actions and are excluded and counted.</li>
 * </ul>
 * Only what the legacy row proves is written: no invented before/after values, no actor, no outcome other than SUCCESS (the legacy tables
 * only ever recorded successful changes). Rows that a live event already references ({@code legacy_source}/{@code legacy_id}) are skipped,
 * so a database that ran both the legacy writer and the live recorder never gets a second event for the same fact.
 */
public class IdentityHistoricalBackfill {
    private static final Logger log = LoggerFactory.getLogger(IdentityHistoricalBackfill.class);
    static final String SERVICE = "identity-service";
    private static final Pattern ROLE = Pattern.compile("[A-Z_]{2,32}");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "LOCKED");

    private final JdbcTemplate jdbc;
    private final IdentityAuditRecorder recorder;
    /** null = the legacy TIMESTAMP-without-zone columns have no verified time zone yet: derive it from evidence, else exclude those rows. */
    private ZoneId zone;
    private String zoneBasis;
    private long zoneEvidencePairs;
    private long zoneEvidencePairsRejected;
    /**
     * The legacy wall-clock interval (both ends inclusive) inside which the zone is verified. A row outside it is never converted: it is counted as
     * excluded:TIMEZONE_UNRESOLVED. null = unbounded (only possible with an explicit operator-confirmed zone). Operator-supplied, or - with
     * AUTO and no operator window - the span covered by the reference records themselves.
     */
    private final LocalDateTime windowFrom;
    private final LocalDateTime windowUntil;
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveUntil;
    private final int batchSize;
    private final long limit;
    private final boolean resolveActorByEmail;

    public IdentityHistoricalBackfill(JdbcTemplate jdbc, IdentityAuditRecorder recorder, ZoneId sourceZone, int batchSize, long limit, boolean resolveActorByEmail) {
        this(jdbc, recorder, sourceZone, null, null, batchSize, limit, resolveActorByEmail);
    }

    /**
     * @param windowFrom  first legacy wall-clock instant (inclusive) whose time zone is verified; null = no lower bound
     * @param windowUntil last legacy wall-clock instant (inclusive) whose time zone is verified; null = no upper bound
     */
    public IdentityHistoricalBackfill(JdbcTemplate jdbc, IdentityAuditRecorder recorder, ZoneId sourceZone, LocalDateTime windowFrom, LocalDateTime windowUntil,
                                      int batchSize, long limit, boolean resolveActorByEmail) {
        if (windowFrom != null && windowUntil != null && windowFrom.isAfter(windowUntil)) {
            throw new IllegalArgumentException("the evidence window starts after it ends");
        }
        this.jdbc = jdbc;
        this.recorder = recorder;
        this.zone = sourceZone;
        this.windowFrom = windowFrom;
        this.windowUntil = windowUntil;
        this.effectiveFrom = windowFrom;
        this.effectiveUntil = windowUntil;
        this.zoneBasis = sourceZone == null ? null : windowFrom == null && windowUntil == null ? "OPERATOR_CONFIRMED" : "OPERATOR_CONFIRMED_WINDOW";
        this.batchSize = batchSize;
        this.limit = limit;
        this.resolveActorByEmail = resolveActorByEmail;
    }

    /** @param dryRun when true nothing is written; the manifest then states exactly what an execution would do. */
    public HistoricalImport.Manifest run(boolean dryRun) {
        if (zone == null) {
            deriveZoneFromLinkedLiveEvents();
        }
        HistoricalImport.Manifest manifest = new HistoricalImport.Manifest(SERVICE, dryRun ? "dry-run" : "execute")
                .parameter("sourceTimezone", zone == null ? "UNRESOLVED" : zone.getId()).parameter("timezoneBasis", zoneBasis)
                .parameter("timezoneEvidencePairs", zoneEvidencePairs).parameter("timezoneEvidencePairsRejected", zoneEvidencePairsRejected)
                .parameter("evidenceWindowFrom", effectiveFrom == null ? "NONE" : effectiveFrom.toString())
                .parameter("evidenceWindowUntil", effectiveUntil == null ? "NONE" : effectiveUntil.toString()).parameter("batchSize", batchSize).parameter("limit", limit)
                .parameter("resolveActorByEmail", resolveActorByEmail);
        Set<String> linkedLive = linkedLiveEvents();
        long[] budget = {limit <= 0 ? Long.MAX_VALUE : limit};
        adminUserAudit(manifest, dryRun, linkedLive, budget);
        securityEvent(manifest, dryRun, linkedLive, budget);
        log.info("historical audit import ({}) finished: {}", dryRun ? "dry-run" : "execute", manifest.toJson());
        return manifest;
    }

    /**
     * Reference records: a legacy row that a LIVE event links to was written by the same call, so (legacy wall time) - (event instant) is the
     * writer's UTC offset. Accepted only when every pair agrees on one offset (quarter-hour rounding absorbs the millisecond skew).
     * A reference counts only as evidence for the time it was written: with an operator window, pairs outside it are rejected (a record written
     * after the cutover by the new deployment says nothing about the legacy writer); without one, the zone is verified only for the span the
     * pairs themselves cover. No pairs, or disagreeing pairs, leave the zone UNRESOLVED: the rows are then excluded rather than converted on a guess.
     */
    private void deriveZoneFromLinkedLiveEvents() {
        Set<Long> offsets = new HashSet<>();
        long[] pairs = {0, 0};
        LocalDateTime[] span = {null, null};
        for (String table : new String[]{"admin_user_audit", "security_event"}) {
            if (!tableExists(table)) {
                continue;
            }
            jdbc.query("SELECT EXTRACT(EPOCH FROM (t.created_at - (e.occurred_at AT TIME ZONE 'UTC')))::float8 AS delta, t.created_at AS legacy_time FROM " + table + " t JOIN audit_source_event e "
                    + "ON e.envelope->'metadata'->>'legacy_source' = '" + table + "' AND (e.envelope->'metadata'->>'legacy_id')::bigint = t.id "
                    + "AND coalesce(e.envelope->'metadata'->>'historical_import', '') = ''", (java.sql.ResultSet rs) -> {
                LocalDateTime at = rs.getObject("legacy_time", LocalDateTime.class);
                if (at == null || (windowFrom != null && at.isBefore(windowFrom)) || (windowUntil != null && at.isAfter(windowUntil))) {
                    pairs[1]++;
                    return;
                }
                offsets.add(Math.round(rs.getDouble("delta") / 900.0) * 900L);
                pairs[0]++;
                span[0] = span[0] == null || at.isBefore(span[0]) ? at : span[0];
                span[1] = span[1] == null || at.isAfter(span[1]) ? at : span[1];
            });
        }
        zoneEvidencePairs = pairs[0];
        zoneEvidencePairsRejected = pairs[1];
        if (pairs[0] > 0 && offsets.size() == 1) {
            zone = java.time.ZoneOffset.ofTotalSeconds((int) offsets.iterator().next().longValue());
            boolean operatorWindow = windowFrom != null || windowUntil != null;
            zoneBasis = operatorWindow ? "EVIDENCE_LINKED_LIVE_EVENTS_WINDOW" : "EVIDENCE_LINKED_LIVE_EVENTS_SPAN";
            if (!operatorWindow) {
                effectiveFrom = span[0];
                effectiveUntil = span[1];
            }
        } else {
            zoneBasis = pairs[0] == 0 ? "UNRESOLVED_NO_REFERENCE_RECORDS" : "UNRESOLVED_CONFLICTING_REFERENCE_RECORDS";
        }
    }

    /** The zone is verified for this legacy wall-clock time: a zone exists AND the time lies inside the evidence window (both ends inclusive). */
    private boolean zoneVerifiedFor(LocalDateTime t) {
        return zone != null && (effectiveFrom == null || !t.isBefore(effectiveFrom)) && (effectiveUntil == null || !t.isAfter(effectiveUntil));
    }

    private Instant instant(LocalDateTime t) {
        return t.atZone(zone).toInstant();
    }

    private Set<String> linkedLiveEvents() {
        Set<String> out = new HashSet<>();
        jdbc.query("SELECT envelope->'metadata'->>'legacy_source' AS s, envelope->'metadata'->>'legacy_id' AS i FROM audit_source_event "
                + "WHERE envelope->'metadata' ? 'legacy_id' AND coalesce(envelope->'metadata'->>'historical_import', '') = ''",
                (java.sql.ResultSet rs) -> {
                    out.add(rs.getString("s") + ":" + rs.getString("i"));
                });
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------------ admin_user_audit

    private record AdminRow(long id, String actorEmail, UUID target, String action, String beforeRoles, String afterRoles, String beforeStatus,
                            String afterStatus, LocalDateTime createdAt) {
    }

    private void adminUserAudit(HistoricalImport.Manifest m, boolean dryRun, Set<String> linkedLive, long[] budget) {
        final String src = "admin_user_audit";
        if (!tableExists(src)) {
            m.count(src, "table_absent");
            return;
        }
        long after = 0;
        while (budget[0] > 0) {
            List<AdminRow> rows = jdbc.query("SELECT id, actor_email, target_user_id, action, before_role_set, after_role_set, before_status, after_status, created_at "
                    + "FROM admin_user_audit WHERE id > ? ORDER BY id LIMIT ?", (rs, i) -> new AdminRow(rs.getLong(1), rs.getString(2), rs.getObject(3, UUID.class),
                    rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getObject(9, LocalDateTime.class)), after, batchSize);
            if (rows.isEmpty()) {
                return;
            }
            for (AdminRow r : rows) {
                after = r.id();
                if (budget[0]-- <= 0) {
                    return;
                }
                m.count(src, "scanned");
                if (linkedLive.contains(src + ":" + r.id())) {
                    m.count(src, "ALREADY_PRESENT_LINKED_LIVE");
                    continue;
                }
                AuditFact fact = adminFact(r);
                if (fact == null) {
                    m.count(src, r.action() != null && (r.action().equals("STATUS") || r.action().equals("ROLES")) ? "excluded:INCOMPLETE_LEGACY_ROW" : "excluded:UNSUPPORTED_ACTION");
                    continue;
                }
                if (!zoneVerifiedFor(r.createdAt())) {
                    m.count(src, "excluded:TIMEZONE_UNRESOLVED");
                    continue;
                }
                submit(m, src, HistoricalImport.eventId(SERVICE, src, r.id()), instant(r.createdAt()), fact, dryRun);
            }
        }
    }

    private AuditFact adminFact(AdminRow r) {
        if (r.target() == null || r.createdAt() == null) {
            return null;
        }
        AuditActor actor;
        String actorState;
        UUID resolved = resolveActorByEmail ? uniqueUserByEmail(r.actorEmail()) : null;
        if (resolved != null) {
            actor = new AuditActor("USER", resolved.toString(), null, "NONE", "LEGACY_EMAIL_MATCH");
            actorState = "INFERRED_FROM_EMAIL_UNVERIFIED";
        } else {
            actor = new AuditActor("USER", null, null, "NONE", "UNKNOWN");
            actorState = HistoricalImport.ACTOR_UNKNOWN_LEGACY;
        }
        if ("STATUS".equals(r.action())) {
            if (!validStatus(r.beforeStatus()) || !validStatus(r.afterStatus())) {
                return null;
            }
            return AuditFact.of("ACCOUNT_STATUS_CHANGED", "SUCCESS", actor, "USER", r.target().toString())
                    .before("status", r.beforeStatus()).after("status", r.afterStatus())
                    .metadata("legacy_source", "admin_user_audit", "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER, "actor_state", actorState).build();
        }
        if ("ROLES".equals(r.action())) {
            String before = roleCsv(r.beforeRoles());
            String after = roleCsv(r.afterRoles());
            if (before == null || after == null) {
                return null;
            }
            return AuditFact.of("ROLE_CHANGED", "SUCCESS", actor, "USER", r.target().toString())
                    .before("roles", before).after("roles", after)
                    .metadata("legacy_source", "admin_user_audit", "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER, "actor_state", actorState).build();
        }
        return null;
    }

    private static boolean validStatus(String s) {
        return s != null && STATUSES.contains(s);
    }

    /** "[ADMIN, USER]" as written by Set.toString() -> "ADMIN,USER" (the live event's form); null when it is not a role set. */
    static String roleCsv(String legacy) {
        if (legacy == null) {
            return null;
        }
        String t = legacy.trim();
        if (!t.startsWith("[") || !t.endsWith("]")) {
            return null;
        }
        TreeSet<String> roles = new TreeSet<>();
        String inner = t.substring(1, t.length() - 1).trim();
        if (!inner.isEmpty()) {
            for (String part : inner.split(",")) {
                String role = part.trim();
                if (!ROLE.matcher(role).matches()) {
                    return null;
                }
                roles.add(role);
            }
        }
        return String.join(",", roles);
    }

    private UUID uniqueUserByEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        List<UUID> ids = jdbc.queryForList("SELECT id FROM users WHERE lower(email) = lower(?) LIMIT 2", UUID.class, email);
        return ids.size() == 1 ? ids.get(0) : null;
    }

    // ------------------------------------------------------------------------------------------------------------------ security_event

    private record SecRow(long id, String type, UUID actorUserId, String detail, LocalDateTime createdAt) {
    }

    private void securityEvent(HistoricalImport.Manifest m, boolean dryRun, Set<String> linkedLive, long[] budget) {
        final String src = "security_event";
        if (!tableExists(src)) {
            m.count(src, "table_absent");
            return;
        }
        long after = 0;
        while (budget[0] > 0) {
            List<SecRow> rows = jdbc.query("SELECT id, event_type, actor_user_id, detail, created_at FROM security_event WHERE id > ? ORDER BY id LIMIT ?",
                    (rs, i) -> new SecRow(rs.getLong(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, LocalDateTime.class)), after, batchSize);
            if (rows.isEmpty()) {
                return;
            }
            for (SecRow r : rows) {
                after = r.id();
                if (budget[0]-- <= 0) {
                    return;
                }
                m.count(src, "scanned");
                if (linkedLive.contains(src + ":" + r.id())) {
                    m.count(src, "ALREADY_PRESENT_LINKED_LIVE");
                    continue;
                }
                String action = "ACCOUNT_LOCKOUT".equals(r.type()) ? "ACCOUNT_LOCKED" : "FINAL_ADMIN_PASSWORD_THROTTLE".equals(r.type()) ? "ADMIN_PASSWORD_THROTTLED" : null;
                if (action == null) {
                    m.count(src, "excluded:UNSUPPORTED_EVENT_TYPE");
                    m.count(src, "excludedType:" + (r.type() == null ? "NULL" : r.type().replaceAll("[^A-Za-z0-9_]", "?")));
                    continue;
                }
                if (r.actorUserId() == null || r.createdAt() == null) {
                    m.count(src, "excluded:NO_SUBJECT_USER_OR_TIME");
                    continue;
                }
                AuditActor system = new AuditActor("SYSTEM", null, null, "NONE", "SYSTEM");
                var b = AuditFact.of(action, "SUCCESS", system, "USER", r.actorUserId().toString());
                if ("ACCOUNT_LOCKED".equals(action)) {
                    b.after("status", "LOCKED");
                }
                String trigger = "Automatic failed-password policy".equals(r.detail()) ? "FAILED_PASSWORD_POLICY" : null;
                b.metadata("trigger", trigger, "legacy_source", "security_event", "legacy_id", r.id(), "historical_import", HistoricalImport.MARKER,
                        "actor_state", HistoricalImport.ACTOR_SYSTEM_BY_POLICY);
                if (!zoneVerifiedFor(r.createdAt())) {
                    m.count(src, "excluded:TIMEZONE_UNRESOLVED");
                    continue;
                }
                submit(m, src, HistoricalImport.eventId(SERVICE, src, r.id()), instant(r.createdAt()), b.build(), dryRun);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------------ shared

    private void submit(HistoricalImport.Manifest m, String src, UUID eventId, Instant at, AuditFact fact, boolean dryRun) {
        m.eligible(src, eventId);
        Result result = recorder.recordHistorical(eventId, at, fact, dryRun);
        m.count(src, result.name());
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('public." + table + "') IS NOT NULL", Boolean.class));
    }
}
