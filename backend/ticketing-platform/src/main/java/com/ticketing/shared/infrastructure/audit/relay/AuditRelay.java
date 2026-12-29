package com.ticketing.shared.infrastructure.audit.relay;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Audit relay (doc 27 section 4). Three separate short database steps around the network call, which itself holds no transaction,
 * no connection and no row lock:
 * <ol>
 *   <li>CLAIM: one short transaction flips a batch of due rows to CLAIMED with a fresh {@code claim_token} and a lease, then commits.</li>
 *   <li>SEND: the envelope is read with a plain SELECT and handed to the {@link AuditEventSender}.</li>
 *   <li>ACK / FAIL: one short transaction, fenced by {@code claim_token}; a worker whose lease was reclaimed matches zero rows.</li>
 * </ol>
 * Delivery is at-least-once: an expired lease or a lost ack republishes the same event id, which the central ingest absorbs. This does
 * not claim exactly-once delivery. All time comparisons use the database clock.
 */
public class AuditRelay {
    private static final Logger log = LoggerFactory.getLogger(AuditRelay.class);

    public record Claimed(UUID eventId, UUID claimToken, int attempts) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AuditEventSender sender;
    private final String topic;
    private final int batchSize;
    private final Duration lease;
    private final Duration baseBackoff;
    private final Duration maxBackoff;
    private final Counter published;
    private final Counter failed;
    private final Counter ackLost;

    public AuditRelay(JdbcTemplate jdbc, PlatformTransactionManager tm, AuditEventSender sender, String topic, int batchSize, Duration lease,
                      Duration baseBackoff, Duration maxBackoff, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(tm);
        this.sender = sender;
        this.topic = topic;
        this.batchSize = batchSize;
        this.lease = lease;
        this.baseBackoff = baseBackoff;
        this.maxBackoff = maxBackoff;
        MeterRegistry registry = meters == null ? new io.micrometer.core.instrument.simple.SimpleMeterRegistry() : meters;
        this.published = Counter.builder("audit_relay_published_total").register(registry);
        this.failed = Counter.builder("audit_relay_publish_failures_total").register(registry);
        this.ackLost = Counter.builder("audit_ledger_ack_lost_total").register(registry);
    }

    /** One relay pass: claim, publish each claimed event outside any transaction, acknowledge or fail it. @return events acknowledged as PUBLISHED. */
    public int runOnce(String worker) {
        assertNoTransaction();
        List<Claimed> claimed = claim(worker);
        int ok = 0;
        for (Claimed c : claimed) {
            try {
                Stored stored = read(c.eventId());
                sender.send(topic, stored.key(), stored.envelope());
            } catch (Exception e) {
                failed.increment();
                fail(c, e.getClass().getSimpleName());
                log.warn("Audit event {} publication failed (attempt {}): {}", c.eventId(), c.attempts(), e.getClass().getSimpleName());
                continue;
            }
            if (acknowledge(c)) {
                ok++;
                published.increment();
            }
        }
        return ok;
    }

    /** T1: short claim transaction, committed before any network call. */
    public List<Claimed> claim(String worker) {
        List<Claimed> rows = tx.execute(status -> jdbc.query("""
                WITH c AS (
                    SELECT event_id FROM audit_delivery_state
                     WHERE status <> 'PUBLISHED' AND next_attempt_at <= now()
                       AND (status = 'PENDING' OR lease_expires_at < now())
                     ORDER BY next_attempt_at, event_id
                     LIMIT ? FOR UPDATE SKIP LOCKED)
                UPDATE audit_delivery_state d
                   SET status = 'CLAIMED', claim_owner = ?, claim_token = gen_random_uuid(),
                       lease_expires_at = now() + make_interval(secs => ?), attempts = d.attempts + 1, updated_at = now()
                  FROM c WHERE d.event_id = c.event_id
                RETURNING d.event_id, d.claim_token, d.attempts
                """, (rs, i) -> new Claimed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3)),
                batchSize, worker, (double) lease.toSeconds()));
        return rows == null ? new ArrayList<>() : rows;
    }

    /** T2: fenced acknowledgement. @return false when the lease was lost (the row is not touched). */
    public boolean acknowledge(Claimed c) {
        Integer n = tx.execute(status -> jdbc.update("""
                UPDATE audit_delivery_state
                   SET status = 'PUBLISHED', published_at = now(), claim_owner = NULL, claim_token = NULL, lease_expires_at = NULL,
                       last_error = NULL, updated_at = now()
                 WHERE event_id = ? AND claim_token = ? AND status = 'CLAIMED'
                """, c.eventId(), c.claimToken()));
        boolean done = n != null && n == 1;
        if (!done) {
            ackLost.increment();
        }
        return done;
    }

    /** T2': fenced failure: back to PENDING with exponential backoff. Never terminal. */
    public boolean fail(Claimed c, String errorCode) {
        Integer n = tx.execute(status -> jdbc.update("""
                UPDATE audit_delivery_state
                   SET status = 'PENDING', claim_owner = NULL, claim_token = NULL, lease_expires_at = NULL, last_error = ?,
                       next_attempt_at = now() + make_interval(secs => LEAST(?::double precision, ?::double precision * power(2, GREATEST(attempts - 1, 0)))),
                       updated_at = now()
                 WHERE event_id = ? AND claim_token = ? AND status = 'CLAIMED'
                """, truncate(errorCode), (double) maxBackoff.toSeconds(), (double) baseBackoff.toSeconds(), c.eventId(), c.claimToken()));
        return n != null && n == 1;
    }

    private record Stored(String key, String envelope) {
    }

    /** Plain read: no transaction, no lock; the envelope is immutable. Kafka key: {@link com.ticketing.audit.contract.PartitionKeys} (resourceType|percent-encoded resourceId, event id fallback); no global or commit order is implied. */
    private Stored read(UUID eventId) {
        return jdbc.queryForObject("SELECT envelope->'resource'->>'type', envelope->'resource'->>'id', envelope::text FROM audit_source_event WHERE event_id = ?",
                (rs, i) -> new Stored(com.ticketing.audit.contract.PartitionKeys.of(rs.getString(1), rs.getString(2), eventId.toString()), rs.getString(3)), eventId);
    }

    private static String truncate(String s) {
        return s == null ? null : s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static void assertNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The audit relay must not run inside a transaction: no connection or lock may be held across Kafka I/O");
        }
    }
}
