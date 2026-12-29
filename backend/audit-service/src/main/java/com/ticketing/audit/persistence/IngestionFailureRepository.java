package com.ticketing.audit.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Records sanitized ingestion failures. A repeated failure for the same (event_id, kind, incoming_fingerprint) increments
 * {@code occurrences} instead of adding a row (E-14, TL-approved key). Callers pass ids and codes only - never payloads or parser text.
 */
@Repository
public class IngestionFailureRepository {
    private final JdbcTemplate jdbc;

    public IngestionFailureRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Failures that know the event id aggregate on (event_id, kind, incoming_fingerprint). */
    public void recordForEvent(UUID eventId, String kind, String sourceService, String reasonCode, String incomingFingerprint,
                               String storedFingerprint, String topic, Integer partition, Long offset) {
        jdbc.update("""
                INSERT INTO audit_ingestion_failures (kind, event_id, source_service, reason_code, incoming_fingerprint, stored_fingerprint,
                    kafka_topic, kafka_partition, kafka_offset)
                VALUES (?,?,?,?,?,?,?,?,?)
                ON CONFLICT (event_id, kind, incoming_fingerprint) WHERE event_id IS NOT NULL
                DO UPDATE SET occurrences = audit_ingestion_failures.occurrences + 1, last_seen_at = now()""",
                kind, eventId, sourceService, reasonCode, incomingFingerprint, storedFingerprint, topic, partition, offset);
    }

    /** Failures without a usable event id (unparseable messages) aggregate on their Kafka coordinates. */
    public void recordWithoutEvent(String kind, String sourceService, String reasonCode, String topic, Integer partition, Long offset) {
        jdbc.update("""
                INSERT INTO audit_ingestion_failures (kind, source_service, reason_code, kafka_topic, kafka_partition, kafka_offset)
                VALUES (?,?,?,?,?,?)
                ON CONFLICT (kafka_topic, kafka_partition, kafka_offset, kind) WHERE event_id IS NULL AND kafka_topic IS NOT NULL
                DO UPDATE SET occurrences = audit_ingestion_failures.occurrences + 1, last_seen_at = now()""",
                kind, sourceService, reasonCode, topic, partition, offset);
    }

    /** The fingerprint already stored for an event id (null when none); used only to describe an integrity conflict. */
    public String storedFingerprint(UUID eventId) {
        return jdbc.queryForList("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, eventId).stream().findFirst().map(String::trim).orElse(null);
    }
}
