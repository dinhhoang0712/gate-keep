package com.ticketing.identity.audit;

import com.ticketing.audit.contract.CanonicalJson;
import com.ticketing.audit.contract.ContractException;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.audit.contract.JsonNull;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transactional audit recorder (doc 27 section 3).
 * <ul>
 *   <li>{@link #recordInTransaction}: the SUCCESS path. {@code MANDATORY}: it joins the caller's business transaction, so the
 *       audit row commits or rolls back with the business change and a rolled-back action leaves no success event. Calling it
 *       without a transaction fails instead of silently creating its own (which could persist a SUCCESS event for work that
 *       later rolls back).</li>
 *   <li>{@link #recordDurably}: DENIED / FAILURE facts and the self-contained recorder transactions. Runs in its own short
 *       transaction (PROPAGATION_REQUIRED after an explicit no-active-transaction guard, never a nested REQUIRES_NEW) and refuses to run while a transaction is already active, so it can never hold a second pooled connection
 *       while the caller holds one (the nested-REQUIRES_NEW starvation proven by E-13); raising the pool size is not the fix.</li>
 * </ul>
 * Every envelope is built, fingerprinted and verified against the shared contract (schema, event-specific allowlist, size)
 * before it is stored, so the source can never emit an event the central service would reject.
 */
@Component
public class IdentityAuditRecorder {
    static final String SOURCE_SERVICE = "identity-service";
    private static final Pattern SAFE_CORRELATION = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;
    private final EnvelopeVerifier verifier;

    public IdentityAuditRecorder(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                 @Value("${audit.contract.max-envelope-bytes:32768}") int maxEnvelopeBytes) {
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
        this.verifier = EnvelopeVerifier.defaultVerifier(maxEnvelopeBytes);
    }

    /** SUCCESS path: joins the business transaction. @return the event id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID recordInTransaction(AuditFact fact) {
        return store(fact);
    }

    /** DENIED / FAILURE path: own short transaction, only legal when no transaction is active. @return the event id. */
    public UUID recordDurably(AuditFact fact) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("recordDurably must run after the outer transaction has ended and released its connection");
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED); // after the guard there is no outer transaction, so this starts exactly one new one; never nested
        return template.execute(status -> store(fact));
    }

    private UUID store(AuditFact fact) {
        if (com.ticketing.audit.contract.HistoricalImport.claimsImport(fact.metadata())) {
            throw new IllegalArgumentException("only the historical importer may set metadata.historical_import");
        }
        try {
            Long seq = jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('audit_source_event', 'source_seq'))", Long.class);
            UUID eventId = UUID.randomUUID();
            Instant now = Instant.now();
            Built built = build(seq, eventId, fact, now);
            jdbc.update("INSERT INTO audit_source_event (source_seq, event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?, ?, ?, ?, ?::jsonb, ?)",
                    seq, eventId, "1.0", built.fingerprint(), built.canonical(), Timestamp.from(now));
            jdbc.update("INSERT INTO audit_delivery_state (event_id) VALUES (?)", eventId);
            return eventId;
        } catch (ContractException e) {
            throw new AuditRecordingException("Audit event for action " + fact.action() + " violates the event contract: " + e.code(), e);
        }
    }

    private record Built(String canonical, String fingerprint) {
    }

    /** Builds, fingerprints and contract-verifies one envelope. Throws ContractException when the source would emit a bad event. */
    private Built build(long seq, UUID eventId, AuditFact fact, Instant occurredAt) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId.toString());
        envelope.put("schemaVersion", "1.0");
        envelope.put("sourceService", SOURCE_SERVICE);
        envelope.put("sourceSeq", seq);
        envelope.put("domain", "IDENTITY");
        envelope.put("actor", actorMap(fact.actor()));
        envelope.put("action", fact.action());
        envelope.put("resource", Map.of("type", fact.resourceType(), "id", orNull(fact.resourceId())));
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("eventId", JsonNull.INSTANCE);
        envelope.put("scope", scope);
        envelope.put("outcome", fact.outcome());
        envelope.put("reasonCode", orNull(fact.reasonCode()));
        envelope.put("occurredAt", com.ticketing.audit.contract.CanonicalTimestamp.normalize(occurredAt.toString()));
        envelope.put("clientObservedAt", JsonNull.INSTANCE);
        envelope.put("correlationId", orNull(correlationId()));
        envelope.put("causationId", JsonNull.INSTANCE);
        envelope.put("requestId", JsonNull.INSTANCE);
        envelope.put("before", payload(fact.before()));
        envelope.put("after", payload(fact.after()));
        envelope.put("metadata", payload(fact.metadata()));
        String fingerprint = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(envelope));
        envelope.put("fingerprint", fingerprint);
        String canonical = CanonicalJson.canonicalize(envelope);
        verifier.verify(canonical); // schema + allowlist + size + fingerprint
        return new Built(canonical, fingerprint);
    }

    /**
     * WP12-12 historical import of ONE legacy fact into this source ledger, with the original timestamp and a deterministic id. Own short
     * transaction; refuses to run inside another one. A dry run builds and contract-verifies the envelope and looks the id up, but writes
     * nothing and consumes no sequence value. An id that already exists is ALREADY_PRESENT only when it describes the same action and
     * resource; anything else is a CONFLICT and nothing is written.
     */
    public com.ticketing.audit.contract.HistoricalImport.Result recordHistorical(UUID eventId, Instant occurredAt, AuditFact fact, boolean dryRun) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("recordHistorical must not run inside another transaction");
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        // a dry-run is a READ ONLY transaction: the database itself refuses any write (nextval, INSERT) it might attempt
        template.setReadOnly(dryRun);
        return template.execute(status -> {
            try {
                // existing id first: no sequence value is consumed for a repeat (gaps are legal, but an idempotent re-run should not burn them)
                List<Map<String, Object>> existing = jdbc.queryForList("SELECT envelope->>'action' AS action, envelope->'resource'->>'id' AS resource_id, "
                        + "envelope->'metadata'->>'legacy_id' AS legacy_id FROM audit_source_event WHERE event_id = ?", eventId);
                Long seq = dryRun || !existing.isEmpty() ? Long.valueOf(1) : jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('audit_source_event', 'source_seq'))", Long.class);
                Built built = build(seq, eventId, fact, occurredAt);
                if (!existing.isEmpty()) {
                    Map<String, Object> e = existing.get(0);
                    Object legacy = fact.metadata() == null ? null : fact.metadata().get("legacy_id");
                    boolean same = fact.action().equals(e.get("action")) && String.valueOf(fact.resourceId()).equals(String.valueOf(e.get("resource_id")))
                            && (legacy == null || e.get("legacy_id") == null || String.valueOf(legacy).equals(e.get("legacy_id")));
                    return same ? com.ticketing.audit.contract.HistoricalImport.Result.ALREADY_PRESENT : com.ticketing.audit.contract.HistoricalImport.Result.CONFLICT;
                }
                if (dryRun) {
                    return com.ticketing.audit.contract.HistoricalImport.Result.WOULD_INSERT;
                }
                jdbc.update("INSERT INTO audit_source_event (source_seq, event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?, ?, ?, ?, ?::jsonb, ?)",
                        seq, eventId, "1.0", built.fingerprint(), built.canonical(), Timestamp.from(occurredAt));
                jdbc.update("INSERT INTO audit_delivery_state (event_id) VALUES (?)", eventId);
                return com.ticketing.audit.contract.HistoricalImport.Result.INSERTED;
            } catch (ContractException e) {
                throw new AuditRecordingException("Historical audit event for action " + fact.action() + " violates the event contract: " + e.code(), e);
            }
        });
    }

    private static Object payload(Map<String, Object> m) {
        if (m == null) {
            return JsonNull.INSTANCE;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, v == null ? JsonNull.INSTANCE : v instanceof Integer i ? Long.valueOf(i) : v));
        return out;
    }

    private static Map<String, Object> actorMap(AuditActor actor) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", actor.type());
        m.put("id", orNull(actor.id()));
        m.put("authorizedRoles", actor.roles() == null ? JsonNull.INSTANCE : (List<Object>) (List<?>) actor.roles());
        m.put("roleSource", actor.roleSource());
        return m;
    }

    private static Object orNull(String value) {
        return value == null ? JsonNull.INSTANCE : value;
    }

    private static String correlationId() {
        String id = MDC.get("correlationId");
        return id != null && SAFE_CORRELATION.matcher(id).matches() ? id : null;
    }
}
