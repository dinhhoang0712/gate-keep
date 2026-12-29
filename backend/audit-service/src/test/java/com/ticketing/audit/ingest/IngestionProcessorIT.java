package com.ticketing.audit.ingest;

import com.ticketing.audit.persistence.AuditPostgresSupportAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** WP12-06: classification and durable outcome of every record kind, against real PostgreSQL as the least-privileged runtime role. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class IngestionProcessorIT {
    static final List<String> dltReasons = new ArrayList<>();
    static final AtomicBoolean dltDown = new AtomicBoolean();

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        DeadLetterPublisher fakeDlt() {
            return (topic, p, o, key, value, kind, reason) -> {
                if (dltDown.get()) {
                    throw new java.io.IOException("dlt down");
                }
                dltReasons.add(kind + ":" + reason);
            };
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupportAccess.register(r);
    }

    static final String ID_TOPIC = "audit.events.identity.v1";
    static final String TK_TOPIC = "audit.events.ticketing.v1";
    static final AtomicLong seq = new AtomicLong(1000);

    @Autowired IngestionProcessor processor;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        dltReasons.clear();
        dltDown.set(false);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void validEventIsStoredThenRedeliveryIsADuplicateAndNothingIsRewritten() throws Exception {
        UUID id = UUID.randomUUID();
        String json = IngestFixtures.role(id, seq.incrementAndGet());
        assertThat(processor.process(ID_TOPIC, 0, 1, null, json)).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        assertThat(processor.process(ID_TOPIC, 0, 1, null, json)).isEqualTo(IngestionProcessor.Outcome.DUPLICATE);
        assertThat(count("SELECT count(*) FROM audit_events WHERE event_id = ?", id)).isEqualTo(1);
        assertThat(dltReasons).isEmpty();
    }

    /** BATCH-12B: the central store tells an imported historical event from a live one. */
    @Test
    void anEventCarryingTheHistoricalImportMarkerIsStoredAsImportedAndOthersAsLive() throws Exception {
        UUID live = UUID.randomUUID();
        UUID historical = UUID.randomUUID();
        assertThat(processor.process(ID_TOPIC, 0, 40, null, IngestFixtures.role(live, seq.incrementAndGet()))).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        String hist = IngestFixtures.build("role-changed.json", historical, seq.incrementAndGet(),
                m -> m.put("metadata", new java.util.LinkedHashMap<>(java.util.Map.of("historical_import", "HISTORICAL_V1", "actor_state", "UNKNOWN_LEGACY_ACTOR",
                        "legacy_source", "admin_user_audit", "legacy_id", 7L))));
        assertThat(processor.process(ID_TOPIC, 0, 41, null, hist)).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        // a forged marker (no legacy identity, a legacy source this service's importer does not read, or a wrong marker value) is refused, never stored
        for (var forged : java.util.List.of(
                java.util.Map.<String, Object>of("historical_import", "HISTORICAL_V1", "actor_state", "UNKNOWN_LEGACY_ACTOR"),
                java.util.Map.<String, Object>of("historical_import", "HISTORICAL_V1", "legacy_source", "checkin_records", "legacy_id", 1L),
                java.util.Map.<String, Object>of("historical_import", "yes", "legacy_source", "admin_user_audit", "legacy_id", 1L))) {
            UUID fake = UUID.randomUUID();
            String forgedEvent = IngestFixtures.build("role-changed.json", fake, seq.incrementAndGet(), m -> m.put("metadata", new java.util.LinkedHashMap<>(forged)));
            assertThat(processor.process(ID_TOPIC, 0, 42, null, forgedEvent)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Integer.class, fake)).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT origin FROM audit_events WHERE event_id = ?", String.class, live)).isEqualTo("LIVE");
        assertThat(jdbc.queryForObject("SELECT origin FROM audit_events WHERE event_id = ?", String.class, historical)).isEqualTo("IMPORTED");
    }

    @Test
    void sameEventIdWithDifferentContentIsAnIntegrityConflictQuarantinedAndTheStoredRowIsUntouched() throws Exception {
        UUID id = UUID.randomUUID();
        long s = seq.incrementAndGet();
        String first = IngestFixtures.role(id, s);
        String other = IngestFixtures.build("role-changed.json", id, s, m -> m.put("correlationId", "other-correlation"));
        assertThat(processor.process(ID_TOPIC, 0, 2, null, first)).isEqualTo(IngestionProcessor.Outcome.INSERTED);
        String stored = jdbc.queryForObject("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, id).trim();
        assertThat(processor.process(ID_TOPIC, 0, 3, null, other)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(processor.process(ID_TOPIC, 0, 3, null, other)).as("repeat is aggregated, still quarantined").isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(jdbc.queryForObject("SELECT fingerprint FROM audit_events WHERE event_id = ?", String.class, id).trim()).isEqualTo(stored);
        var row = jdbc.queryForMap("SELECT kind, occurrences, stored_fingerprint FROM audit_ingestion_failures WHERE event_id = ?", id);
        assertThat(row.get("kind")).isEqualTo("INTEGRITY_CONFLICT");
        assertThat(row.get("occurrences")).isEqualTo(2);
        assertThat(String.valueOf(row.get("stored_fingerprint")).trim()).isEqualTo(stored);
        assertThat(dltReasons).contains("INTEGRITY_CONFLICT:FINGERPRINT_CONFLICT");
    }

    @Test
    void envelopeFromTheWrongSourceForTheTopicIsQuarantined() throws Exception {
        UUID id = UUID.randomUUID();
        // a ticketing envelope arriving on the identity topic
        assertThat(processor.process(ID_TOPIC, 0, 4, null, IngestFixtures.device(id, seq.incrementAndGet()))).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(count("SELECT count(*) FROM audit_events WHERE event_id = ?", id)).isZero();
        assertThat(jdbc.queryForObject("SELECT kind FROM audit_ingestion_failures WHERE event_id = ?", String.class, id)).isEqualTo("SOURCE_MISMATCH");
    }

    @Test
    void forgedFingerprintMalformedJsonUnknownTopicAndNullValueAreQuarantinedNotDropped() throws Exception {
        UUID id = UUID.randomUUID();
        String good = IngestFixtures.role(id, seq.incrementAndGet());
        String forged = good.replaceFirst("\"fingerprint\":\"[0-9a-f]{64}\"", "\"fingerprint\":\"" + "a".repeat(64) + "\"");
        assertThat(processor.process(ID_TOPIC, 1, 10, null, forged)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(processor.process(ID_TOPIC, 1, 11, null, "{not json")).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(processor.process(ID_TOPIC, 1, 12, null, null)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(processor.process("some.other.topic", 1, 13, null, good)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(count("SELECT count(*) FROM audit_events WHERE event_id = ?", id)).isZero();
        assertThat(count("SELECT count(*) FROM audit_ingestion_failures WHERE kafka_topic = ? AND kafka_partition = 1", ID_TOPIC)).isGreaterThanOrEqualTo(2);
        assertThat(dltReasons).hasSize(4);
    }

    @Test
    void quarantineWhenTheDeadLetterTopicIsDownIsTransientButTheFailureIsAlreadyDurable() throws Exception {
        dltDown.set(true);
        UUID id = UUID.randomUUID();
        String bad = IngestFixtures.build("role-changed.json", id, seq.incrementAndGet(), m -> m.put("action", "NOT_A_CATALOG_ACTION"));
        assertThatThrownBy(() -> processor.process(ID_TOPIC, 2, 20, null, bad)).isInstanceOf(TransientIngestionException.class);
        assertThat(count("SELECT count(*) FROM audit_ingestion_failures WHERE event_id = ?", id)).isEqualTo(1);
        dltDown.set(false);
        assertThat(processor.process(ID_TOPIC, 2, 20, null, bad)).isEqualTo(IngestionProcessor.Outcome.QUARANTINED);
        assertThat(dltReasons).hasSize(1);
    }
}
