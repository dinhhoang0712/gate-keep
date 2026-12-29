package com.ticketing.audit.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.contract.ContractException;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.audit.contract.PartitionKeys;
import com.ticketing.audit.persistence.AuditEventRepository;
import com.ticketing.audit.persistence.IngestionFailureRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Processes ONE Kafka record to a durable outcome. It returns normally only when the record is durably handled, so the caller may then
 * acknowledge its offset: stored (INSERTED), already stored with the same fingerprint (DUPLICATE), or quarantined (a sanitized row in
 * audit_ingestion_failures AND a dead-letter publication). Anything that may succeed later throws {@link TransientIngestionException}
 * and the offset must not be acknowledged. Nothing is silently discarded; a payload is never written to a log or to the failure table.
 * <p>
 * Delivery is at-least-once; the idempotent insert (event id unique, fingerprint compared) makes redelivery harmless. This is not an
 * exactly-once claim.
 */
@Component
public class IngestionProcessor {
    private static final Logger log = LoggerFactory.getLogger(IngestionProcessor.class);
    private static final Set<String> SYNTAX_CODES = Set.of("SYNTAX", "NOT_OBJECT", "TRAILING_CONTENT", "DUPLICATE_KEY", "LONE_SURROGATE", "DEPTH",
            "INPUT_TOO_LARGE", "NUMBER_NEGATIVE_ZERO", "NUMBER_NOT_INTEGER", "NUMBER_OUT_OF_RANGE", "UNSUPPORTED_VALUE", "TIMESTAMP_SYNTAX");

    public enum Outcome { INSERTED, DUPLICATE, QUARANTINED }

    private final EnvelopeVerifier verifier;
    private final AuditEventRepository events;
    private final IngestionFailureRepository failures;
    private final DeadLetterPublisher dlt;
    private final IngestionProperties props;
    private final MeterRegistry meters;
    private final ObjectMapper mapper = new ObjectMapper();

    public IngestionProcessor(AuditEventRepository events, IngestionFailureRepository failures, DeadLetterPublisher dlt, IngestionProperties props,
                              MeterRegistry meters) {
        this.verifier = EnvelopeVerifier.defaultVerifier(props.getMaxEnvelopeBytes());
        this.events = events;
        this.failures = failures;
        this.dlt = dlt;
        this.props = props;
        this.meters = meters;
    }

    public Outcome process(String topic, int partition, long offset, String key, String value) {
        return handle(topic, partition, offset, key, value, props.getTopics().get(topic), true);
    }

    /**
     * WP12-07 replay: a stored envelope fetched from its source's point endpoint goes through the SAME verification, source-identity check and
     * idempotent insert as a Kafka record. There is no Kafka position (null coordinates) and no dead-letter publication; a failure is still a
     * durable sanitized row in audit_ingestion_failures. The envelope is stored as it is: event id, fingerprint and occurredAt are the source's.
     */
    public Outcome processReplay(String expectedSource, String envelopeJson) {
        return handle(null, null, null, null, envelopeJson, expectedSource, false);
    }

    private Outcome handle(String topic, Integer partition, Long offset, String key, String value, String expectedSource, boolean publishDlt) {
        if (value == null) {
            return quarantine(publishDlt, topic, partition, offset, key, null, "DESERIALIZATION", "NULL_VALUE", null, null, expectedSource);
        }
        EnvelopeVerifier.Verified verified;
        try {
            verified = verifier.verify(value);
        } catch (ContractException e) {
            String kind = switch (e.code()) {
                case "FORBIDDEN_FIELD" -> "FORBIDDEN_FIELD";
                case "SOURCE_SERVICE_MISMATCH" -> "SOURCE_MISMATCH";
                default -> SYNTAX_CODES.contains(e.code()) ? "DESERIALIZATION" : "INVALID_SCHEMA";
            };
            return quarantine(publishDlt, topic, partition, offset, key, value, kind, e.code(), uuid(hint(value, "eventId")), hex(hint(value, "fingerprint")), expectedSource);
        } catch (RuntimeException e) {
            return quarantine(publishDlt, topic, partition, offset, key, value, "UNEXPECTED_ERROR", e.getClass().getSimpleName(), null, null, expectedSource);
        }
        String source = (String) verified.envelope().get("sourceService");
        UUID eventId = UUID.fromString((String) verified.envelope().get("eventId"));
        if (expectedSource == null || !expectedSource.equals(source)) {
            return quarantine(publishDlt, topic, partition, offset, key, value, "SOURCE_MISMATCH", "TOPIC_SOURCE_MISMATCH", eventId.toString(), verified.fingerprint(), source);
        }
        if (key != null && !key.equals(PartitionKeys.ofEnvelope(value))) {
            // The key only routes; content is authoritative. A wrong key is still recorded so a misbehaving producer is visible.
            meters.counter("audit_ingest_key_mismatch_total", "source", source).increment();
        }
        if (verified.envelope().get("metadata") instanceof java.util.Map<?, ?> md && com.ticketing.audit.contract.HistoricalImport.claimsImport(md)
                && !com.ticketing.audit.contract.HistoricalImport.isTrustedImport(source, md)) {
            // only the owning service's importer may label an event as historical; a forged or malformed marker never becomes LIVE or IMPORTED
            return quarantine(publishDlt, topic, partition, offset, key, value, "INVALID_SCHEMA", "UNTRUSTED_HISTORICAL_MARKER", eventId.toString(), verified.fingerprint(), source);
        }
        AuditEventRepository.Result result;
        try {
            result = events.insertIfAbsent(verified, topic, partition, offset);
        } catch (DataAccessException e) {
            meters.counter("audit_ingest_transient_total", "reason", "DATABASE").increment();
            throw new TransientIngestionException("DATABASE_UNAVAILABLE", e);
        }
        return switch (result) {
            case INSERTED -> count(Outcome.INSERTED, source);
            case DUPLICATE -> count(Outcome.DUPLICATE, source);
            case CONFLICT -> quarantine(publishDlt, topic, partition, offset, key, value, "INTEGRITY_CONFLICT", "FINGERPRINT_CONFLICT", eventId.toString(), verified.fingerprint(), source);
            case SEQ_COLLISION -> quarantine(publishDlt, topic, partition, offset, key, value, "SEQ_COLLISION", "SOURCE_SEQ_COLLISION", eventId.toString(), verified.fingerprint(), source);
            case UNCLASSIFIED -> throw new TransientIngestionException("UNCLASSIFIED_CONFLICT", null);
        };
    }

    private Outcome count(Outcome o, String source) {
        meters.counter("audit_ingest_events_total", "outcome", o.name(), "source", source).increment();
        return o;
    }

    private Outcome quarantine(boolean publishDlt, String topic, Integer partition, Long offset, String key, String value, String kind, String reason, String eventId,
                               String fingerprint, String source) {
        try {
            if (eventId != null) {
                recordForEvent(UUID.fromString(eventId), kind, source, reason, fingerprint, topic, partition, offset);
            } else {
                failures.recordWithoutEvent(kind, source, reason, topic, partition, offset);
            }
        } catch (DataAccessException e) {
            meters.counter("audit_ingest_transient_total", "reason", "DATABASE").increment();
            throw new TransientIngestionException("DATABASE_UNAVAILABLE", e);
        }
        if (!publishDlt) {
            meters.counter("audit_ingest_quarantined_total", "kind", kind).increment();
            return Outcome.QUARANTINED;
        }
        try {
            dlt.publish(topic, partition, offset, key, value, kind, reason);
        } catch (Exception e) {
            // The durable failure row exists, so nothing is lost; the partition is held and retried until the dead-letter topic accepts it.
            meters.counter("audit_ingest_transient_total", "reason", "DLT").increment();
            throw new TransientIngestionException("DLT_UNAVAILABLE", e);
        }
        meters.counter("audit_ingest_quarantined_total", "kind", kind).increment();
        log.warn("Quarantined record topic={} partition={} offset={} kind={} reason={}", topic, partition, offset, kind, reason);
        return Outcome.QUARANTINED;
    }

    private void recordForEvent(UUID eventId, String kind, String source, String reason, String fingerprint, String topic, Integer partition, Long offset) {
        String stored = null;
        if ("INTEGRITY_CONFLICT".equals(kind)) {
            stored = failures.storedFingerprint(eventId);
        }
        failures.recordForEvent(eventId, kind, source, reason, fingerprint, stored, topic, partition, offset);
    }

    /** Best-effort, tolerant read of one top-level member of a message that failed verification. Never throws and never logs content. */
    private String hint(String value, String member) {
        try {
            JsonNode n = mapper.readTree(value).path(member);
            return n.isTextual() ? n.asText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String uuid(String s) {
        try {
            return s == null ? null : UUID.fromString(s).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String hex(String s) {
        return s != null && s.matches("[0-9a-f]{64}") ? s : null;
    }
}
