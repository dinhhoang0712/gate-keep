package com.ticketing.audit.persistence;

import com.ticketing.audit.contract.EnvelopeVerifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Idempotent, append-only persistence of verified envelopes. {@code insertIfAbsent} never updates: a repeat of the same event id is
 * a DUPLICATE (same fingerprint) or a CONFLICT (different fingerprint); the stored row is never touched (E-14).
 * The insert uses a bare {@code ON CONFLICT DO NOTHING} (no arbiter): with an arbiter on event_id only, a concurrent delivery of the
 * same event raced into the (source_service, source_seq) unique constraint and raised an error (found by AuditSchemaIT). A conflict on a
 * different event id with the same source sequence is reported as SEQ_COLLISION and nothing is written.
 */
@Repository
public class AuditEventRepository {
    /** Only INSERTED and DUPLICATE (same event id, same fingerprint) are ingestion success; every other result must be recorded as a failure. */
    public enum Result {
        INSERTED, DUPLICATE, CONFLICT, SEQ_COLLISION,
        /** DO NOTHING fired but neither the event id nor the source sequence explains it (e.g. a concurrent rollback): retry, never ack as success. */
        UNCLASSIFIED;

        public boolean isSuccess() {
            return this == INSERTED || this == DUPLICATE;
        }
    }

    private static final String INSERT = """
            INSERT INTO audit_events (event_id, schema_version, source_service, source_seq, domain, actor_type, actor_id, actor_roles, role_source,
                action, resource_type, resource_id, scope_event_id, outcome, reason_code, occurred_at, client_observed_at, correlation_id,
                causation_id, request_id, before_state, after_state, metadata, fingerprint, kafka_topic, kafka_partition, kafka_offset, origin)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb,?::jsonb,?,?,?,?,?)
            ON CONFLICT DO NOTHING""";

    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();

    public AuditEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @SuppressWarnings("unchecked")
    public Result insertIfAbsent(EnvelopeVerifier.Verified v, String topic, Integer partition, Long offset) {
        Map<String, Object> e = v.envelope();
        Map<String, Object> actor = (Map<String, Object>) e.get("actor");
        Map<String, Object> resource = (Map<String, Object>) e.get("resource");
        Map<String, Object> scope = (Map<String, Object>) e.get("scope");
        UUID eventId = UUID.fromString((String) e.get("eventId"));
        int n = jdbc.update(con -> {
            var ps = con.prepareStatement(INSERT);
            int i = 1;
            ps.setObject(i++, eventId);
            ps.setString(i++, (String) e.get("schemaVersion"));
            ps.setString(i++, (String) e.get("sourceService"));
            ps.setLong(i++, (Long) e.get("sourceSeq"));
            ps.setString(i++, (String) e.get("domain"));
            ps.setString(i++, (String) actor.get("type"));
            ps.setString(i++, str(actor.get("id")));
            List<Object> roles = actor.get("authorizedRoles") instanceof List<?> l ? (List<Object>) l : null;
            Array arr = roles == null ? null : con.createArrayOf("text", roles.toArray());
            ps.setArray(i++, arr);
            ps.setString(i++, (String) actor.get("roleSource"));
            ps.setString(i++, (String) e.get("action"));
            ps.setString(i++, (String) resource.get("type"));
            ps.setString(i++, str(resource.get("id")));
            ps.setObject(i++, scope.get("eventId") instanceof String s ? UUID.fromString(s) : null);
            ps.setString(i++, (String) e.get("outcome"));
            ps.setString(i++, str(e.get("reasonCode")));
            ps.setTimestamp(i++, Timestamp.from(Instant.parse((String) e.get("occurredAt"))));
            ps.setTimestamp(i++, e.get("clientObservedAt") instanceof String s ? Timestamp.from(Instant.parse(s)) : null);
            ps.setString(i++, str(e.get("correlationId")));
            ps.setObject(i++, e.get("causationId") instanceof String s ? UUID.fromString(s) : null);
            ps.setString(i++, str(e.get("requestId")));
            ps.setString(i++, jsonOrNull(e.get("before")));
            ps.setString(i++, jsonOrNull(e.get("after")));
            ps.setString(i++, jsonOrNull(e.get("metadata")));
            ps.setString(i++, v.fingerprint());
            ps.setString(i++, topic);
            ps.setObject(i++, partition);
            ps.setObject(i++, offset);
            // BATCH-12B: an event written by a historical import (metadata.historical_import, set by the owning service's importer) is IMPORTED, never LIVE
            ps.setString(i, com.ticketing.audit.contract.HistoricalImport.isTrustedImport((String) e.get("sourceService"), e.get("metadata") instanceof Map<?, ?> md ? md : null) ? "IMPORTED" : "LIVE");
            return ps;
        });
        if (n == 1) {
            return Result.INSERTED;
        }
        // ON CONFLICT DO NOTHING proves only that SOME unique constraint fired; classify it explicitly and never report success otherwise.
        List<String> stored = jdbc.queryForList("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, eventId);
        if (!stored.isEmpty()) {
            return stored.get(0).trim().equals(v.fingerprint()) ? Result.DUPLICATE : Result.CONFLICT;
        }
        List<UUID> holder = jdbc.queryForList("SELECT event_id FROM audit_events WHERE source_service = ? AND source_seq = ?", UUID.class,
                e.get("sourceService"), e.get("sourceSeq"));
        if (!holder.isEmpty() && !holder.get(0).equals(eventId)) {
            return Result.SEQ_COLLISION;
        }
        return Result.UNCLASSIFIED;
    }

    private static String str(Object o) {
        return o instanceof String s ? s : null;
    }

    private String jsonOrNull(Object o) {
        if (!(o instanceof Map)) {
            return null;
        }
        return com.ticketing.audit.contract.CanonicalJson.canonicalize(o);
    }
}
