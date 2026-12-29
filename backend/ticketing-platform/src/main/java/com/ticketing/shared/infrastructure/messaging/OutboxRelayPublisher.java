package com.ticketing.shared.infrastructure.messaging;

import com.ticketing.shared.infrastructure.persistence.OutboxEventEntity;
import com.ticketing.shared.infrastructure.persistence.SpringDataOutboxEventJpaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Relays outbox rows to Kafka. Polls {@code outbox_events} for rows where
 * {@code published_at IS NULL}, publishes each one (topic = the row's topic column, key = the
 * row's aggregate_id, value = the row's already-serialized JSON payload), and stamps
 * {@code published_at} on success. A row that fails to publish is simply left unpublished and
 * retried on the next poll - "at least once" delivery, which is why consumers (checkin-service,
 * notification-service) must dedupe by eventId. Identical pattern to order-service's own
 * OutboxRelayPublisher.
 */
/** Disable with {@code ticketing.outbox.relay.enabled=false} (default true = unchanged). */
@Component
@ConditionalOnProperty(name = "ticketing.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class OutboxRelayPublisher {

    private static final long SEND_TIMEOUT_SECONDS = 5L;
    private static final int RELAY_BATCH_SIZE = 500;

    private final SpringDataOutboxEventJpaRepository outboxEventJpaRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * The whole batch is handed to the producer before the first acknowledgement is awaited: waiting row by row capped the
     * relay at about 50 events/s, so ticket issuance lagged tens of seconds behind payment during a sale (PERF-01).
     * Per-key ordering is the producer's (idempotent by default); a row is stamped only after its own acknowledgement.
     */
    @Scheduled(fixedDelayString = "${ticketing.outbox.relay.delay-ms:500}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEventEntity> pendingEvents = outboxEventJpaRepository.findPendingForRelay(RELAY_BATCH_SIZE);
        if (pendingEvents.isEmpty()) {
            return;
        }

        log.debug("Relaying {} pending outbox event(s) to Kafka", pendingEvents.size());
        List<CompletableFuture<?>> sends = new ArrayList<>(pendingEvents.size());
        for (OutboxEventEntity event : pendingEvents) {
            CompletableFuture<?> send = send(event);
            sends.add(send);
            if (send.isCompletedExceptionally() && brokerUnavailable(send)) {
                break; // Kafka is unreachable: every further send would block just as long.
            }
        }
        for (int i = 0; i < sends.size(); i++) {
            if (!markPublished(pendingEvents.get(i), sends.get(i))) {
                break; // release the transaction now, the next poll retries the rest
            }
        }
    }

    private CompletableFuture<?> send(OutboxEventEntity event) {
        try {
            return kafkaTemplate.send(event.getTopic(), event.getAggregateId(), event.getPayload());
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Returns false when the batch should be abandoned (broker unreachable or interrupted). */
    private boolean markPublished(OutboxEventEntity event, CompletableFuture<?> send) {
        try {
            send.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            event.setPublishedAt(Instant.now());
            outboxEventJpaRepository.save(event);
            log.info("Relayed outbox event {} (type={}) to topic {}", event.getEventId(), event.getEventType(), event.getTopic());
        } catch (Exception e) {
            log.error("Failed to relay outbox event {} (type={}) to topic {} - will retry on next poll",
                    event.getEventId(), event.getEventType(), event.getTopic(), e);
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                return false;
            }
            return !brokerUnavailable(e);
        }
        return true;
    }

    private static boolean brokerUnavailable(CompletableFuture<?> failed) {
        try {
            failed.getNow(null);
            return false;
        } catch (RuntimeException e) {
            return brokerUnavailable(e);
        }
    }

    /** A timeout means the broker is unreachable: the rest of the batch would only hold the transaction for as long again. */
    private static boolean brokerUnavailable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.util.concurrent.TimeoutException
                    || cause instanceof org.apache.kafka.common.errors.TimeoutException) {
                return true;
            }
        }
        return false;
    }
}
