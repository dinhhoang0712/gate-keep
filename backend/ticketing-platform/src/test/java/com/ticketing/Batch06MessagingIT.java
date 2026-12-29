package com.ticketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.QrPayloadSignerPort;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.domain.model.TicketQrClaims;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;

/**
 * BATCH-06 mandatory assertions that are about MESSAGING and therefore need a REAL isolated broker (Category B): the
 * Testcontainers Kafka + PostgreSQL started for this class are the only endpoints this context can reach (the global
 * isolation guard fails the context otherwise). Outbox row -> relay -> broker -> {@code @KafkaListener} -> state change.
 * Duplicate delivery, consumer stop/start, signer failure with retry and a recovery race are exercised against the real
 * consumer group {@value #GROUP}, not against a mocked producer.
 */
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import({TestcontainersConfiguration.class, Batch06MessagingIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ticketing.payment.allow-force-outcome=true",
        "ticketing.payment.success-rate=1.0"
})
class Batch06MessagingIT {

    static final String GROUP = "ticketing-platform-catalog";
    private static final String BUYER = "msg-buyer@example.com";

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTestConfig {
        @Bean
        @ServiceConnection
        KafkaContainer kafka() {
            return new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"));
        }
        @Bean org.apache.kafka.clients.admin.NewTopic paymentCompleted() { return new org.apache.kafka.clients.admin.NewTopic("payment-completed", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic paymentFailed() { return new org.apache.kafka.clients.admin.NewTopic("payment-failed", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic paymentRefunded() { return new org.apache.kafka.clients.admin.NewTopic("payment-refunded", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic ticketIssued() { return new org.apache.kafka.clients.admin.NewTopic("ticket-issued", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic ticketVoided() { return new org.apache.kafka.clients.admin.NewTopic("ticket-voided", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic ticketReserved() { return new org.apache.kafka.clients.admin.NewTopic("ticket-reserved", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic ticketResend() { return new org.apache.kafka.clients.admin.NewTopic("ticket-resend-requested", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic emailVerification() { return new org.apache.kafka.clients.admin.NewTopic("email-verification-requested", 1, (short) 1); }
        @Bean org.apache.kafka.clients.admin.NewTopic passwordReset() { return new org.apache.kafka.clients.admin.NewTopic("password-reset-requested", 1, (short) 1); }
    }

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserveTickets;
    @Autowired CreatePaymentRequestUseCase createPayment;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<Object, Object> producer;
    @Autowired KafkaContainer kafka;
    @Autowired KafkaListenerEndpointRegistry registry;
    @Autowired ObjectMapper json;
    @SpyBean QrPayloadSignerPort signer;

    private TicketType type(int quota, long price, int maxEntries, int bundle) {
        var event = createEvent.createEvent(new CreateEventCommand(
                "MSG event " + UUID.randomUUID(), "Venue", Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        return createTicketType.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "T-" + UUID.randomUUID(), price, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), maxEntries, bundle));
    }

    private ReservationResult reserve(TicketType t, int qty) {
        return reserveTickets.reserveTickets(new ReserveTicketCommand(BUYER, t.getTicketTypeId(), qty, "Buyer", "msg-" + UUID.randomUUID() + "@example.com"));
    }

    private int ticketsIn(UUID reservation, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = ?", Integer.class, reservation, status);
    }

    private int[] counters(TicketType t) {
        return jdbc.query("SELECT reserved_count, issued_count FROM ticket_types WHERE ticket_type_id = ?",
                rs -> { rs.next(); return new int[]{rs.getInt(1), rs.getInt(2)}; }, t.getTicketTypeId());
    }

    private int issuedOutboxRows(ReservationResult r) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'ticket-issued' AND aggregate_id IN "
                + "(SELECT ticket_id::text FROM tickets WHERE reservation_id = ?)", Integer.class, r.reservationId());
    }

    private List<String> qrs(UUID reservation) {
        return jdbc.queryForList("SELECT qr_payload FROM tickets WHERE reservation_id = ? ORDER BY ticket_id", String.class, reservation);
    }

    private UUID pay(ReservationResult r) {
        return createPayment.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, r.reservationId(), "COMPLETED")).getPaymentRequestId();
    }

    private void awaitIssued(ReservationResult r, int n) {
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(ticketsIn(r.reservationId(), "ISSUED")).isEqualTo(n));
    }

    /** The group has committed everything currently on the topic (so a message published before the call was processed). */
    private void awaitGroupCaughtUp(String topic) throws Exception {
        TopicPartition tp = new TopicPartition(topic, 0);
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", kafka.getBootstrapServers()))) {
            await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> {
                long end = admin.listOffsets(Map.of(tp, OffsetSpec.latest())).all().get(5, TimeUnit.SECONDS).get(tp).offset();
                var committed = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS).get(tp);
                assertThat(committed).isNotNull();
                assertThat(committed.offset()).isGreaterThanOrEqualTo(end);
            });
        }
    }

    private void publishPaymentCompleted(ReservationResult r, UUID paymentId) throws Exception {
        String body = json.writeValueAsString(Map.of("eventId", UUID.randomUUID(), "reservationId", r.reservationId(), "paymentRequestId", paymentId));
        producer.send("payment-completed", r.reservationId().toString(), body).get(10, TimeUnit.SECONDS);
    }

    private List<MessageListenerContainer> catalogContainers() {
        return registry.getListenerContainers().stream().filter(c -> GROUP.equals(c.getGroupId())).toList();
    }

    // ---- TC-TKT-01-S4 / TC-QR-05: duplicate delivery on the real broker, QR never re-signed ----
    @Test
    void TC_TKT_01_S4_TC_QR_05_aPaymentCompletedDeliveredAgainThroughTheBrokerIssuesNothingNewAndNeverResigns() throws Exception {
        TicketType t = type(10, 25_000, 1, 1);
        ReservationResult r = reserve(t, 2);
        UUID paymentId = pay(r);                       // outbox -> relay -> broker -> consumer (delivery #1)
        awaitIssued(r, 2);
        List<String> qrBefore = qrs(r.reservationId());
        int[] countersBefore = counters(t);
        int outboxBefore = issuedOutboxRows(r);
        Mockito.clearInvocations(signer);

        publishPaymentCompleted(r, paymentId);          // delivery #2 and #3: identical logical event, new broker offsets
        publishPaymentCompleted(r, paymentId);
        awaitGroupCaughtUp("payment-completed");

        assertThat(ticketsIn(r.reservationId(), "ISSUED")).as("ticket count stable").isEqualTo(2);
        assertThat(qrs(r.reservationId())).as("QR payload unchanged: confirm twice does not re-sign").isEqualTo(qrBefore);
        assertThat(counters(t)).isEqualTo(countersBefore);
        assertThat(issuedOutboxRows(r)).as("no second ticket-issued outbox event (no duplicate email)").isEqualTo(outboxBefore).isEqualTo(2);
        Mockito.verify(signer, Mockito.never()).sign(any());
    }

    // ---- TC-TKT-01-S5 / TC-QR-06: the signer fails on the 2nd ticket; nothing partial is visible; broker retry recovers ----
    @Test
    void TC_TKT_01_S5_TC_QR_06_aSignerFailureOnTheSecondTicketRollsBackTheWholeReservationAndTheRetryIssuesIt() throws Exception {
        TicketType t = type(10, 25_000, 1, 1);
        ReservationResult r = reserve(t, 2);
        Set<UUID> ids = new java.util.HashSet<>();
        r.tickets().forEach(x -> ids.add(x.getTicketId()));
        int[] before = counters(t);
        AtomicBoolean failedOnce = new AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicInteger signsInFailedAttempt = new java.util.concurrent.atomic.AtomicInteger();
        Mockito.doAnswer(inv -> {
            TicketQrClaims c = inv.getArgument(0);
            if (ids.contains(c.ticketId()) && !failedOnce.get()) {
                if (signsInFailedAttempt.incrementAndGet() == 2) {    // 2nd ticket of the first attempt
                    failedOnce.set(true);
                    throw new IllegalStateException("signer unavailable (injected)");
                }
            }
            return inv.callRealMethod();
        }).when(signer).sign(any());

        pay(r);
        await().atMost(Duration.ofSeconds(40)).untilTrue(failedOnce);
        Thread.sleep(300);                              // inside the 1 s consumer back-off: the failed attempt is rolled back, no retry yet
        assertThat(ticketsIn(r.reservationId(), "ISSUED")).as("no partial ISSUED").isZero();
        assertThat(ticketsIn(r.reservationId(), "RESERVED")).isEqualTo(2);
        assertThat(counters(t)).as("counters unchanged by the failed attempt").isEqualTo(before);
        assertThat(issuedOutboxRows(r)).isZero();

        awaitIssued(r, 2);                              // the broker redelivery (error-handler back-off) re-runs the whole reservation
        assertThat(counters(t)).containsExactly(before[0] - 2, before[1] + 2);
        assertThat(issuedOutboxRows(r)).isEqualTo(2);
        assertThat(qrs(r.reservationId())).doesNotContainNull();
    }

    // ---- TC-CR-03 / TC-TKT-08-03: consumer down, event waits on the broker; restart + racing recovery sweeps issue exactly once ----
    @Test
    void TC_CR_03_TC_TKT_08_03_aConsumerRestartedAfterTheEventWasPublishedAndRacingRecoveryCallsIssueExactlyOnce() throws Exception {
        TicketType t = type(10, 25_000, 1, 1);
        ReservationResult r = reserve(t, 2);
        int[] before = counters(t);
        List<MessageListenerContainer> containers = catalogContainers();
        assertThat(containers).isNotEmpty();
        containers.forEach(MessageListenerContainer::stop);
        try {
            pay(r);
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM outbox_events WHERE topic = 'payment-completed' AND published_at IS NOT NULL AND payload LIKE ?",
                    Integer.class, "%" + r.reservationId() + "%")).isPositive());
            Thread.sleep(1500);
            assertThat(ticketsIn(r.reservationId(), "ISSUED")).as("consumer down: nothing issued yet").isZero();
        } finally {
            // restart the consumer while four recovery-style confirm calls hit the same reservation at the same instant
            ExecutorService pool = Executors.newFixedThreadPool(5);
            CyclicBarrier barrier = new CyclicBarrier(5);
            List<Future<?>> fs = new ArrayList<>();
            fs.add(pool.submit(() -> { barrier.await(); containers.forEach(MessageListenerContainer::start); return null; }));
            for (int i = 0; i < 4; i++) {
                fs.add(pool.submit(() -> { barrier.await(); confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId())); return null; }));
            }
            for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
            pool.shutdown();
        }
        awaitIssued(r, 2);
        awaitGroupCaughtUp("payment-completed");
        assertThat(ticketsIn(r.reservationId(), "ISSUED")).isEqualTo(2);
        assertThat(counters(t)).containsExactly(before[0] - 2, before[1] + 2);
        assertThat(issuedOutboxRows(r)).as("no duplicate issuance/counter/email").isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT qr_payload) FROM tickets WHERE reservation_id = ?", Integer.class, r.reservationId())).isEqualTo(2);
    }

    // ---- TC-TKT-02-02: a stale payment-failed after COMPLETED must not cancel issued tickets ----
    @Test
    void TC_TKT_02_02_aStalePaymentFailedAfterCompletedDoesNotCancelOrReleaseAnything() throws Exception {
        TicketType t = type(10, 25_000, 1, 1);
        ReservationResult r = reserve(t, 2);
        UUID paymentId = pay(r);
        awaitIssued(r, 2);
        int[] before = counters(t);
        String body = json.writeValueAsString(Map.of("eventId", UUID.randomUUID(), "reservationId", r.reservationId(),
                "paymentRequestId", paymentId, "reason", "stale failure"));
        producer.send("payment-failed", r.reservationId().toString(), body).get(10, TimeUnit.SECONDS);
        awaitGroupCaughtUp("payment-failed");

        assertThat(ticketsIn(r.reservationId(), "ISSUED")).isEqualTo(2);
        assertThat(ticketsIn(r.reservationId(), "CANCELLED")).isZero();
        assertThat(counters(t)).as("quota conserved").isEqualTo(before);
    }

    // ---- TC-TKT-01-S6: bundle 3 x quantity 2 with an amount not divisible by the ticket count ----
    @Test
    void TC_TKT_01_S6_aBundleOrderIssuesQuantityTimesBundleSizeTicketsAndTheirPricesSumToThePaymentTotal() {
        TicketType t = type(20, 1_000_001, 1, 3);
        ReservationResult r = reserve(t, 2);
        assertThat(r.tickets()).hasSize(6);
        var payment = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, r.reservationId(), "COMPLETED"));
        awaitIssued(r, 6);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, r.reservationId()))
                .as("ticket count = quantity x bundleSize").isEqualTo(6);
        long sum = jdbc.queryForObject("SELECT sum(price_cents) FROM tickets WHERE reservation_id = ?", Long.class, r.reservationId());
        assertThat(sum).as("sum(price_cents) = payment total").isEqualTo(payment.getAmountCents()).isEqualTo(r.totalCents());
        assertThat(jdbc.queryForObject("SELECT max(price_cents) - min(price_cents) FROM tickets WHERE reservation_id = ?", Long.class, r.reservationId()))
                .as("remainder spread, never lost").isLessThanOrEqualTo(1L);
        assertThat(counters(t)).containsExactly(0, 6);
    }
}
