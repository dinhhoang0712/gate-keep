package com.ticketing.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.TestcontainersConfiguration;
import com.ticketing.notification.infrastructure.messaging.dto.TicketIssuedEvent;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** WP10-03: real Kafka + PostgreSQL. A ticket-issued record becomes exactly one durable delivery row (no SMTP involved - the worker is
 * disabled here); a Kafka redelivery of the same event adds nothing; a malformed record is retried and dead-lettered, never silently dropped. */
// Close this class's Spring context (and with it its PostgreSQL/Kafka Testcontainers) as soon as the class finishes, so only
// one set of containers is alive at a time instead of one per cached context until the JVM exits.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest"
})
@Import({TestcontainersConfiguration.class, TicketEmailKafkaIT.KafkaTestConfig.class})
class TicketEmailKafkaIT {
    private static final String ISSUED_TOPIC = "ticket-issued";
    private static final String DLT_TOPIC = ISSUED_TOPIC + ".DLT";
    private static final String NOTIFICATION_GROUP = "ticketing-platform-notification";

    @Autowired
    private KafkaTemplate<String, String> producer;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private com.ticketing.notification.application.port.TokenSealerPort sealer;

    @Test
    void aKafkaRecordBecomesOneDurableDeliveryAndRedeliveryAddsNothing() throws Exception {
        TicketIssuedEvent event = ticketIssued();
        String payload = json.writeValueAsString(event);
        publish(event, payload);
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(deliveryCount(event.eventId())).isEqualTo(1));

        var duplicate = publish(event, payload);
        var partition = new TopicPartition(duplicate.topic(), duplicate.partition());
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", kafka.getBootstrapServers()))) {
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                var offsets = admin.listConsumerGroupOffsets(NOTIFICATION_GROUP).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
                assertThat(offsets).containsKey(partition);
                assertThat(offsets.get(partition).offset()).isGreaterThan(duplicate.offset());
            });
        }
        assertThat(deliveryCount(event.eventId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status || ':' || attempts FROM notification_deliveries WHERE dedup_key = ?", String.class,
                "TICKET_ISSUED:" + event.eventId())).isEqualTo("PENDING:0");
        assertThat(jdbc.queryForObject("SELECT payload FROM notification_deliveries WHERE dedup_key = ?", String.class,
                "TICKET_ISSUED:" + event.eventId())).doesNotContain("signed-qr-payload");
    }

    @Test
    void aMalformedRecordIsRetriedThenDeadLetteredNotDropped() throws Exception {
        UUID eventId = UUID.randomUUID();
        // no recipient: cannot be turned into a delivery
        TicketIssuedEvent bad = new TicketIssuedEvent(eventId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "x", " ", "qr",
                Instant.now(), Instant.now().plusSeconds(60), Instant.now());
        String payload = json.writeValueAsString(bad);
        var dltPartition = new TopicPartition(DLT_TOPIC, 0);
        try (var consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", kafka.getBootstrapServers(), "default.api.timeout.ms", 5_000),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.assign(List.of(dltPartition));
            consumer.seekToBeginning(List.of(dltPartition));
            publish(bad, payload);
            var failed = KafkaTestUtils.getSingleRecord(consumer, DLT_TOPIC, Duration.ofSeconds(70));
            assertThat(failed.value()).isEqualTo(payload);
        }
        assertThat(deliveryCount(eventId)).isZero();
    }

    @Test
    void aWaitlistOfferRedeliveredByKafkaCreatesOneDeliveryAndASealedVerificationTokenNeverRestsInPlaintext() throws Exception {
        UUID reservation = UUID.randomUUID(), entry = UUID.randomUUID();
        String offer = json.writeValueAsString(new com.ticketing.notification.infrastructure.messaging.dto.WaitlistOfferedEvent(
                UUID.randomUUID(), entry, "Lê Thu Hà", "thuha-" + entry + "@example.test", reservation, "Hội thảo", 2, Instant.now().plusSeconds(600)));
        for (int i = 0; i < 3; i++) producer.send("waitlist-offered", entry.toString(), offer).get(10, TimeUnit.SECONDS);
        // a different verification request, produced the way identity does (sealed)
        String id = UUID.randomUUID().toString(), mailTo = "verify-" + id + "@example.test";
        String sealed = sealer.seal("EMAIL_VERIFICATION", id, mailTo, "plaintext-token-xyz");
        String verification = json.writeValueAsString(new com.ticketing.notification.domain.event.EmailVerificationRequestedEvent(id, mailTo, "U", null, sealed));
        producer.send("email-verification-requested", id, verification).get(10, TimeUnit.SECONDS);
        producer.send("email-verification-requested", id, verification).get(10, TimeUnit.SECONDS);

        String key = "WAITLIST_OFFERED:" + entry + ":" + reservation;
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, key)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, "EMAIL_VERIFICATION:" + id)).isEqualTo(1);
        });
        Thread.sleep(3000); // let the redeliveries drain before asserting nothing was added
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, "EMAIL_VERIFICATION:" + id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payload FROM notification_deliveries WHERE dedup_key = ?", String.class, "EMAIL_VERIFICATION:" + id))
                .doesNotContain("plaintext-token-xyz");
    }

    @Test
    void replayedHistoricalAccountTokensAreSkippedAndNeverStoredWhileAFreshOneIsQueuedSealed() throws Exception {
        long now = System.currentTimeMillis();
        String oldVerify = UUID.randomUUID().toString(), oldReset = UUID.randomUUID().toString(), fresh = UUID.randomUUID().toString();
        String oldVerifyMail = "old-v-" + oldVerify + "@qa.test", oldResetMail = "old-r-" + oldReset + "@qa.test", freshMail = "new-r-" + fresh + "@qa.test";
        // legacy producers: plaintext token. 30 h old (verification lives 24 h), 2 h old (reset lives 1 h), and 5 min old.
        send("email-verification-requested", oldVerify, now - 30L * 3600_000,
                json.writeValueAsString(new com.ticketing.notification.domain.event.EmailVerificationRequestedEvent(oldVerify, oldVerifyMail, "U", "historic-verify-token", null)));
        send("password-reset-requested", oldReset, now - 2L * 3600_000,
                json.writeValueAsString(new com.ticketing.notification.domain.event.PasswordResetRequestedEvent(oldReset, oldResetMail, "U", "historic-reset-token", null)));
        send("password-reset-requested", fresh, now - 5L * 60_000,
                json.writeValueAsString(new com.ticketing.notification.domain.event.PasswordResetRequestedEvent(fresh, freshMail, "U", "recent-reset-token", null)));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key IN (?,?,?)", Integer.class,
                    "EMAIL_VERIFICATION:" + oldVerify, "PASSWORD_RESET:" + oldReset, "PASSWORD_RESET:" + fresh)).isEqualTo(3);
        });
        for (String[] r : new String[][]{{"EMAIL_VERIFICATION:" + oldVerify}, {"PASSWORD_RESET:" + oldReset}}) {
            assertThat(jdbc.queryForObject("SELECT status || ':' || last_error_code || ':' || coalesce(payload, 'NULL') FROM notification_deliveries WHERE dedup_key = ?",
                    String.class, r[0])).isEqualTo("SKIPPED:TOKEN_EXPIRED_BEFORE_INGESTION:NULL");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM notification_deliveries WHERE dedup_key = ?", String.class, "PASSWORD_RESET:" + fresh)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT payload FROM notification_deliveries WHERE dedup_key = ?", String.class, "PASSWORD_RESET:" + fresh))
                .contains("v1.k1.").doesNotContain("recent-reset-token");
        // the same history replayed a second time (an offset reset) adds nothing
        send("email-verification-requested", oldVerify, now - 30L * 3600_000,
                json.writeValueAsString(new com.ticketing.notification.domain.event.EmailVerificationRequestedEvent(oldVerify, oldVerifyMail, "U", "historic-verify-token", null)));
        Thread.sleep(3000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, "EMAIL_VERIFICATION:" + oldVerify)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE payload LIKE '%historic-%'", Integer.class)).isZero();
    }

    private void send(String topic, String key, long timestamp, String value) throws Exception {
        producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>(topic, null, timestamp, key, value)).get(10, TimeUnit.SECONDS);
    }

    private RecordMetadata publish(TicketIssuedEvent event, String payload) throws Exception {
        return producer.send(ISSUED_TOPIC, event.ticketId().toString(), payload).get(10, TimeUnit.SECONDS).getRecordMetadata();
    }

    private int deliveryCount(UUID eventId) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_deliveries WHERE dedup_key = ?", Integer.class, "TICKET_ISSUED:" + eventId);
    }

    private static TicketIssuedEvent ticketIssued() {
        Instant now = Instant.now();
        UUID eventId = UUID.randomUUID();
        return new TicketIssuedEvent(eventId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "Buyer", "buyer-" + eventId + "@example.test", "signed-qr-payload", now, now.plusSeconds(3600), now);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTestConfig {
        @Bean
        @ServiceConnection
        KafkaContainer kafka() {
            return new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"));
        }

        @Bean
        NewTopic ticketIssued() {
            return new NewTopic(ISSUED_TOPIC, 1, (short) 1);
        }

        @Bean
        NewTopic waitlistOffered() {
            return new NewTopic("waitlist-offered", 1, (short) 1);
        }

        @Bean
        NewTopic emailVerification() {
            return new NewTopic("email-verification-requested", 1, (short) 1);
        }

        @Bean
        NewTopic passwordReset() {
            return new NewTopic("password-reset-requested", 1, (short) 1);
        }

        @Bean
        NewTopic ticketIssuedDlt() {
            return new NewTopic(DLT_TOPIC, 1, (short) 1);
        }
    }
}
