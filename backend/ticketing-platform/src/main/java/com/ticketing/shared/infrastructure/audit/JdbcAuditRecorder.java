package com.ticketing.shared.infrastructure.audit;

import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.audit.contract.CanonicalJson;
import com.ticketing.audit.contract.CanonicalTimestamp;
import com.ticketing.audit.contract.ContractException;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.audit.contract.JsonNull;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * Transactional audit recorder for the Ticketing source ledger (doc 27 section 3). Every envelope is built, fingerprinted and verified
 * against the shared contract (schema, event-specific allowlist, size) before it is stored, so the source can never emit an event the
 * central service would reject. Both ledger rows are inserted by the caller's own transaction, so they commit or roll back together with it.
 * <p>
 * {@link #recordDurably} deliberately uses {@code PROPAGATION_REQUIRED}, not {@code REQUIRES_NEW}: it only runs when no transaction is active,
 * and joining the request's open-in-view EntityManager keeps one pooled connection per request (a suspended second connection is the
 * pool-starvation defect found in BATCH-07 and proven again by experiment E-13).
 */
@Component
public class JdbcAuditRecorder implements AuditPort {
    private static final Logger log = LoggerFactory.getLogger(JdbcAuditRecorder.class);
    static final String SOURCE_SERVICE = "ticketing-platform";
    private static final Pattern SAFE_CORRELATION = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final int MAX_VALUE = 512;

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;
    private final AuditActorResolver actors;
    private final EnvelopeVerifier verifier;
    private final boolean enabled;
    private final Counter writeFailures;

    public JdbcAuditRecorder(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, AuditActorResolver actors, MeterRegistry meters,
                             @Value("${audit.contract.max-envelope-bytes:32768}") int maxEnvelopeBytes,
                             @Value("${audit.recording.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
        this.actors = actors;
        this.verifier = EnvelopeVerifier.defaultVerifier(maxEnvelopeBytes);
        this.enabled = enabled;
        this.writeFailures = Counter.builder("audit_source_write_failures_total").register(meters);
        if (!enabled) {
            log.warn("audit.recording.enabled=false: NO audit events are being recorded. This is an emergency switch, not a configuration.");
        }
    }

    @Override
    public AuditActor currentActor() {
        return actors.currentActor();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(AuditFact fact) {
        UUID id = UUID.randomUUID();
        return store(id, fact) ? id : null;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recordOnce(UUID eventId, AuditFact fact) {
        return store(eventId, fact);
    }

    @Override
    public UUID recordDurably(AuditFact fact) {
        UUID id = UUID.randomUUID();
        return inOwnTransaction(() -> store(id, fact)) ? id : null;
    }

    @Override
    public boolean recordOnceDurably(UUID eventId, AuditFact fact) {
        return inOwnTransaction(() -> store(eventId, fact));
    }

    private boolean inOwnTransaction(java.util.function.BooleanSupplier work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("recordDurably must run after the business transaction has ended and released its connection");
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return Boolean.TRUE.equals(template.execute(status -> work.getAsBoolean()));
    }

    /** @return true when a new event was stored; false when the recorder is switched off or a deterministic id already exists. */
    private boolean store(UUID eventId, AuditFact fact) {
        if (com.ticketing.audit.contract.HistoricalImport.claimsImport(fact.metadata())) {
            throw new IllegalArgumentException("only the historical importer may set metadata.historical_import");
        }
        if (!enabled) {
            return false;
        }
        try {
            Long seq = jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('audit_source_event', 'source_seq'))", Long.class);
            Instant now = Instant.now();
            Built built = build(seq, eventId, fact, now);
            int inserted = jdbc.update("""
                    INSERT INTO audit_source_event (source_seq, event_id, schema_version, fingerprint, envelope, occurred_at)
                    VALUES (?, ?, ?, ?, ?::jsonb, ?) ON CONFLICT (event_id) DO NOTHING
                    """, seq, eventId, "1.0", built.fingerprint(), built.canonical(), Timestamp.from(now));
            if (inserted == 0) {
                return false; // deterministic transition id seen before: the first record stands, nothing new is created
            }
            jdbc.update("INSERT INTO audit_delivery_state (event_id) VALUES (?)", eventId);
            return true;
        } catch (ContractException e) {
            writeFailures.increment();
            throw new AuditRecordingException("Audit event for action " + fact.action() + " violates the event contract: " + e.code(), e);
        } catch (RuntimeException e) {
            writeFailures.increment();
            throw e;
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
        envelope.put("domain", domainOf(fact.action()));
        envelope.put("actor", actorMap(fact.actor()));
        envelope.put("action", fact.action());
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("type", fact.resourceType());
        resource.put("id", orNull(fact.resourceId()));
        envelope.put("resource", resource);
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("eventId", fact.scopeEventId() == null ? JsonNull.INSTANCE : fact.scopeEventId().toString());
        envelope.put("scope", scope);
        envelope.put("outcome", fact.outcome());
        envelope.put("reasonCode", orNull(fact.reasonCode()));
        envelope.put("occurredAt", CanonicalTimestamp.normalize(occurredAt.toString()));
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
     * resource; anything else is a CONFLICT and nothing is written. Deliberately NOT part of {@link AuditPort}: business code never imports.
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

    static String domainOf(String action) {
        return switch (action) {
            case "PAYMENT_CAPTURED_OR_CONFIRMED", "PAYMENT_REFUND_REQUESTED", "FINANCIAL_CASE_OPENED", "FINANCIAL_CASE_DISPOSITION",
                 "FINANCIAL_CASE_ACKNOWLEDGED" -> "PAYMENT";
            case "DEVICE_REGISTERED", "DEVICE_REVOKED", "DEVICE_AUTHENTICATED", "ADMISSION_ACCEPTED", "ADMISSION_REJECTED",
                 "ADMISSION_DUPLICATE", "ADMISSION_IDEMPOTENT_REPLAY", "ADMISSION_IDEMPOTENCY_CONFLICT",
                 "ADMISSION_REJECTED_UNAUTHENTICATED" -> "CHECKIN";
            case "OFFLINE_AUTHORITY_DESIGNATED", "OFFLINE_AUTHORITY_STATE_CHANGED", "OFFLINE_AUTHORITY_CLOSED", "OFFLINE_SNAPSHOT_CREATED",
                 "CLOCK_UNCERTAINTY_OBSERVED", "LOCAL_PROVISIONAL_ADMISSION_OBSERVED", "SYNC_BATCH_RECEIVED", "SYNC_BATCH_ACKNOWLEDGED",
                 "SYNC_CONFLICT_DETECTED", "OFFLINE_OBSERVATIONS_RECOVERED" -> "OFFLINE";
            case "REPORT_EXPORTED" -> "REPORTING";
            default -> "CATALOG";
        };
    }

    private static Object payload(Map<String, Object> m) {
        if (m == null) {
            return JsonNull.INSTANCE;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, v == null ? JsonNull.INSTANCE
                : v instanceof Integer i ? Long.valueOf(i)
                : v instanceof String s && s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) : v));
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
