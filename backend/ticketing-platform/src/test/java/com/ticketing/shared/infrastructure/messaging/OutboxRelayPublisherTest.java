package com.ticketing.shared.infrastructure.messaging;

import com.ticketing.shared.infrastructure.persistence.OutboxEventEntity;
import com.ticketing.shared.infrastructure.persistence.SpringDataOutboxEventJpaRepository;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class OutboxRelayPublisherTest {

    private final SpringDataOutboxEventJpaRepository repository = mock(SpringDataOutboxEventJpaRepository.class);
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final OutboxRelayPublisher relay = new OutboxRelayPublisher(repository, kafka);

    private static OutboxEventEntity row(String key) {
        return OutboxEventEntity.builder().eventId(UUID.randomUUID()).aggregateId(key).eventType("t").topic("topic").payload("{}")
                .createdAt(Instant.now()).build();
    }

    private void sendFails(String key, Throwable failure) {
        when(kafka.send(eq("topic"), eq(key), anyString())).thenReturn(CompletableFuture.failedFuture(failure));
    }

    private void sendSucceeds(String key) {
        when(kafka.send(eq("topic"), eq(key), anyString())).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
    }

    @Test
    void unreachableBrokerEndsTheBatchSoTheTransactionIsReleased() {
        OutboxEventEntity first = row("a");
        OutboxEventEntity second = row("b");
        when(repository.findPendingForRelay(500)).thenReturn(List.of(first, second));
        sendFails("a", new TimeoutException("no metadata"));

        relay.relayPendingEvents();

        verify(kafka, never()).send(eq("topic"), eq("b"), anyString());
        assertThat(first.getPublishedAt()).isNull();
    }

    @Test
    void aRejectedRecordDoesNotBlockTheRowsBehindIt() {
        OutboxEventEntity poison = row("a");
        OutboxEventEntity next = row("b");
        when(repository.findPendingForRelay(500)).thenReturn(List.of(poison, next));
        sendFails("a", new RecordTooLargeException("too big"));
        sendSucceeds("b");

        relay.relayPendingEvents();

        assertThat(poison.getPublishedAt()).isNull();
        assertThat(next.getPublishedAt()).isNotNull();
    }
}
