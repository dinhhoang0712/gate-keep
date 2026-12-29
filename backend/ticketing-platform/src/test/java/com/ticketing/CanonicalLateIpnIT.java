package com.ticketing;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.infrastructure.vnpay.VnpaySigner;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * TC-FIN-02 over a real HTTP server, real PostgreSQL and a real Kafka broker: a provider IPN (signed with the production
 * HMAC scheme, verified by the production signature check) that lands AFTER the event was cancelled. Nothing is mocked in the
 * payment/catalog logic. Automatic refund processing is switched off (reconcile interval) so the durable obligation
 * (REFUND_REQUIRED) can be observed; the refund itself belongs to BATCH-05.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, CanonicalLateIpnIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.payment.provider=vnpay",
        "ticketing.payment.vnpay.tmn-code=TMN",
        "ticketing.payment.vnpay.initiation-enabled=true",
        "ticketing.payment.vnpay.recovery-enabled=true",
        "ticketing.payment.vnpay.hash-secret=IT-SECRET",
        "ticketing.payment.vnpay.return-url=http://localhost/return",
        "ticketing.payment.vnpay.api-url=http://127.0.0.1:1/unreachable",
        "ticketing.payment.reconcile.interval-ms=3600000"
})
class CanonicalLateIpnIT {

    private static final String SECRET = "IT-SECRET";
    private static final String ORG = "organizer@example.com";
    
    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTestConfig {
        @Bean @ServiceConnection KafkaContainer kafka() { return new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0")); }
        @Bean NewTopic t1() { return new NewTopic("payment-completed", 1, (short) 1); }
        @Bean NewTopic t2() { return new NewTopic("payment-failed", 1, (short) 1); }
        @Bean NewTopic t3() { return new NewTopic("payment-refunded", 1, (short) 1); }
        @Bean NewTopic t4() { return new NewTopic("ticket-issued", 1, (short) 1); }
        @Bean NewTopic t5() { return new NewTopic("ticket-voided", 1, (short) 1); }
        @Bean NewTopic t6() { return new NewTopic("ticket-reserved", 1, (short) 1); }
        @Bean NewTopic t7() { return new NewTopic("ticket-resend-requested", 1, (short) 1); }
        @Bean NewTopic t8() { return new NewTopic("email-verification-requested", 1, (short) 1); }
        @Bean NewTopic t9() { return new NewTopic("password-reset-requested", 1, (short) 1); }
    }

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase createPayment;
    @Autowired UpdateEventUseCase updateEvent;

    private Map<String, String> ipn(PaymentRequest p, long amount, String code, String status, String txnNo) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("vnp_TxnRef", p.getTxnRef());
        m.put("vnp_TmnCode", "TMN");
        m.put("vnp_Amount", String.valueOf(amount));
        m.put("vnp_ResponseCode", code);
        m.put("vnp_TransactionStatus", status);
        m.put("vnp_TransactionNo", txnNo);
        m.put("vnp_PayDate", "20261211101010");
        m.put("vnp_SecureHash", new VnpaySigner(SECRET).signQuery(m));
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> deliver(Map<String, String> params) {
        var b = UriComponentsBuilder.fromPath("/api/payment/vnpay/ipn");
        params.forEach(b::queryParam);
        var response = http.getForEntity(b.build().encode().toUriString(), Map.class);
        assertThat(response.getStatusCode().value()).as("IPN endpoint must answer 200 with a provider code").isEqualTo(200);
        return response.getBody();
    }

    private Map<String, Object> payment(UUID id) {
        return db.queryForMap("SELECT status, provider_txn_no, failure_reason, refund_request_id, refunded_at, amount_cents "
                + "FROM payment_requests WHERE payment_request_id = ?", id);
    }

    private long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    @Test
    void TC_FIN_02_aSuccessfulIpnAfterCancellationIsRecordedAsRefundRequiredNeverIssuesAndIsIdempotent() {
        final String BUYER = "late-" + UUID.randomUUID() + "@example.com";
        var event = createEvent.createEvent(new CreateEventCommand("Late IPN " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null));
        TicketType type = createType.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", 3_000_000, 5,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
        ReservationResult reservation = reserve.reserveTickets(new ReserveTicketCommand(BUYER, type.getTicketTypeId(), 2,
                "Buyer", "late-" + UUID.randomUUID() + "@example.com", null));
        PaymentRequest pending = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservation.reservationId(), null, "1.2.3.4"));
        assertThat(pending.getStatus().name()).isEqualTo("PENDING");
        assertThat(pending.getAmountCents()).isEqualTo(6_000_000L);

        // The organizer cancels while the buyer is still on the bank page.
        updateEvent.updateEvent(new UpdateEventCommand(event.getEventId(), null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, "Artist withdrew", ORG));
        assertThat(db.queryForObject("SELECT status FROM events WHERE event_id = ?", String.class, event.getEventId())).isEqualTo("CANCELLED");
        long issuedBefore = count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", reservation.reservationId());
        assertThat(issuedBefore).isZero();
        long completedEventsBefore = count("SELECT count(*) FROM outbox_events WHERE event_type = 'payment-completed' AND payload LIKE ?",
                "%" + pending.getPaymentRequestId() + "%");

        // A forged callback (wrong amount, original hash) is rejected and changes nothing.
        Map<String, String> forged = ipn(pending, pending.getAmountCents(), "00", "00", "14000099");
        forged.put("vnp_Amount", "1");
        assertThat(deliver(forged)).containsEntry("RspCode", "97");
        // A callback with no signature at all is rejected too.
        Map<String, String> unsigned = ipn(pending, pending.getAmountCents(), "00", "00", "14000099");
        unsigned.remove("vnp_SecureHash");
        assertThat(deliver(unsigned)).containsEntry("RspCode", "97");
        assertThat(payment(pending.getPaymentRequestId()).get("status")).isNotEqualTo("REFUND_REQUIRED").isNotEqualTo("COMPLETED");

        // The genuine, signed, successful callback after cancellation.
        Map<String, String> good = ipn(pending, pending.getAmountCents(), "00", "00", "14000001");
        assertThat(deliver(good)).containsEntry("RspCode", "00");

        Map<String, Object> row = payment(pending.getPaymentRequestId());
        assertThat(row.get("status")).as("captured funds stay represented as an open obligation").isEqualTo("REFUND_REQUIRED");
        assertThat(row.get("provider_txn_no")).as("provider transaction id is retained").isEqualTo("14000001");
        assertThat(((Number) row.get("amount_cents")).longValue()).isEqualTo(6_000_000L);
        assertThat(row.get("refund_request_id")).as("no refund was submitted").isNull();
        assertThat(row.get("refunded_at")).as("never falsely REFUNDED").isNull();

        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", reservation.reservationId()))
                .as("no ticket is issued for a cancelled event").isZero();
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND qr_payload IS NOT NULL", reservation.reservationId()))
                .as("no valid QR is generated").isZero();
        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_type = 'payment-completed' AND payload LIKE ?",
                "%" + pending.getPaymentRequestId() + "%")).as("no fulfilment trigger was published").isEqualTo(completedEventsBefore);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, type.getTicketTypeId()))
                .as("issued counter untouched").isZero();

        // Repeated delivery: idempotent, no duplicate obligation, nothing changes.
        Map<String, Object> afterFirst = payment(pending.getPaymentRequestId());
        assertThat(deliver(good).get("RspCode")).isIn("02", "00");
        assertThat(deliver(good).get("RspCode")).isIn("02", "00");
        assertThat(payment(pending.getPaymentRequestId())).isEqualTo(afterFirst);
        assertThat(count("SELECT count(*) FROM payment_requests WHERE reservation_id = ?", reservation.reservationId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", reservation.reservationId())).isZero();

        // A different provider transaction number for the same payment cannot overwrite the captured identifier.
        deliver(ipn(pending, pending.getAmountCents(), "00", "00", "14000777"));
        assertThat(payment(pending.getPaymentRequestId()).get("provider_txn_no")).isEqualTo("14000001");

        // Kafka is live: confirm nothing downstream issues a ticket within a bounded window.
        await().during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", reservation.reservationId())).isZero());
    }

    /** The same callback racing the cancellation: whichever wins, captured money is never lost and nothing is issued after the cancel. */
    @Test
    void TC_FIN_02_ipnRacingCancellationNeverLosesCapturedFundsAndNeverIssuesAfterTheCancel() throws Exception {
        int refundRequired = 0, completed = 0;
        for (int round = 0; round < 16; round++) {
            final String BUYER = "race-" + UUID.randomUUID() + "@example.com";
            var event = createEvent.createEvent(new CreateEventCommand("IPN race " + UUID.randomUUID(), "Venue",
                    Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null));
            TicketType type = createType.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", 1_000_000, 5,
                    Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
            ReservationResult reservation = reserve.reserveTickets(new ReserveTicketCommand(BUYER, type.getTicketTypeId(), 1,
                    "Buyer", "race-" + UUID.randomUUID() + "@example.com", null));
            PaymentRequest pending = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservation.reservationId(), null, null));
            Map<String, String> good = ipn(pending, pending.getAmountCents(), "00", "00", "15" + String.format("%06d", round));
            int r = round;
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var go = new java.util.concurrent.CountDownLatch(1);
                var a = pool.submit(() -> { go.await(); return deliver(good); });
                var b = pool.submit(() -> {
                    go.await();
                    Thread.sleep(r * 12L); // sweep the cancel across the IPN's processing window so both orders occur
                    return updateEvent.updateEvent(new UpdateEventCommand(event.getEventId(), null, null, null, null, null, null,
                            EventStatus.CANCELLED, null, null, null, false, "race " + r, ORG));
                });
                go.countDown();
                assertThat(a.get(30, java.util.concurrent.TimeUnit.SECONDS)).containsEntry("RspCode", "00");
                b.get(30, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
            assertThat(payment(pending.getPaymentRequestId()).get("provider_txn_no")).isEqualTo("15" + String.format("%06d", round));
            // The settlement may commit before the cancel; fulfilment (Kafka) then either wins (ISSUED, payment COMPLETED) or finds the
            // event cancelled and records the capture as REFUND_REQUIRED without issuing. Both are legal; anything else is a defect.
            await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
                String st = (String) payment(pending.getPaymentRequestId()).get("status");
                long issuedNow = count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", reservation.reservationId());
                assertThat((st.equals("COMPLETED") && issuedNow == 1) || (st.equals("REFUND_REQUIRED") && issuedNow == 0))
                        .as("round %d settled consistently: status=%s issued=%d", r, st, issuedNow).isTrue();
            });
            String status = (String) payment(pending.getPaymentRequestId()).get("status");
            if (status.equals("REFUND_REQUIRED")) refundRequired++; else completed++;
            assertThat(payment(pending.getPaymentRequestId()).get("refunded_at")).as("never falsely REFUNDED").isNull();
        }
        System.out.println("IPN race: refundRequired=" + refundRequired + " completed=" + completed);
    }
}
