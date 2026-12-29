package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.infrastructure.scheduling.ExpireReservationsJob;
import com.ticketing.catalog.infrastructure.security.TicketQrSigner;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.OnlinePaymentUseCase;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.payment.infrastructure.vnpay.VnpaySigner;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.KafkaContainer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

// Close this class's Spring context (and with it its PostgreSQL/Kafka Testcontainers) as soon as the class finishes, so only
// one set of containers is alive at a time instead of one per cached context until the JVM exits.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, VnpayPaymentFlowIT.KafkaTestConfig.class, PaymentRecoveryIT.DltTopic.class})
@TestPropertySource(properties = {
        "server.address=127.0.0.1",
        "management.health.mail.enabled=false",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ticketing.payment.provider=vnpay",
        "ticketing.payment.vnpay.tmn-code=TMN",
        "ticketing.payment.vnpay.initiation-enabled=true",
        "ticketing.payment.vnpay.refund-enabled=true",
        "ticketing.payment.vnpay.recovery-enabled=true",
        "ticketing.payment.vnpay.hash-secret=LOCAL-TEST-SECRET",
        "ticketing.payment.vnpay.return-url=http://localhost/return",
        "ticketing.payment.reconcile.interval-ms=3600000"
})
class PaymentRecoveryIT {
    private static final String BUYER = "runtime-buyer@example.test";
    private static final String ADMIN = "runtime-admin@example.test";
    private static final String ADMIN_TOKEN = "local-runtime-admin";
    private static final VnpaySigner VN_SIGNER = new VnpaySigner("LOCAL-TEST-SECRET");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> RESPONSE = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate",
            "vnp_TransactionNo", "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo");
    private static final List<String> QUERY_RESPONSE = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate",
            "vnp_TransactionNo", "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo",
            "vnp_PromotionCode", "vnp_PromotionAmount");
    private static final Map<String, Boolean> PAID_AT_PROVIDER = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> LOSE_FIRST_REFUND_ACK = new ConcurrentHashMap<>();
    private static final Map<String, Integer> QUERY_CALLS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> REFUND_CALLS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> REFUNDED_AT_PROVIDER = new ConcurrentHashMap<>();
    /** Refund references for which the Provider Simulator answers with the definitive rejection code 95. */
    private static final Map<String, Boolean> REJECT_REFUND = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> SHOW_REFUND_IN_QUERY = new ConcurrentHashMap<>();
    private static final Map<String, String> REFUND_REQUEST_IDS = new ConcurrentHashMap<>();
    /** Per-reference querydr TransactionStatus override (response code stays 00), e.g. 04 / 07 / 01 / 02. */
    private static final Map<String, String> QUERY_STATUS = new ConcurrentHashMap<>();
    private static final ExecutorService PROVIDER_THREADS = Executors.newVirtualThreadPerTaskExecutor();
    private static final HttpServer PROVIDER = startProvider();

    @TestConfiguration(proxyBeanMethods = false)
    static class DltTopic {
        @Bean
        NewTopic testPaymentCompletedDlt() {
            return new NewTopic("payment-completed.DLT", 1, (short) 1);
        }
    }

    @Autowired CreateEventUseCase events;
    @Autowired com.ticketing.catalog.application.port.UpdateEventUseCase updateEvent;
    @Autowired CreateTicketTypeUseCase types;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase createPayment;
    @Autowired GetTicketUseCase tickets;
    @Autowired RegisterDeviceUseCase devices;
    @Autowired OnlinePaymentUseCase onlinePayment;
    @Autowired ExpireReservationsJob expire;
    @Autowired JdbcTemplate db;
    @Autowired com.ticketing.payment.application.port.FinancialCasePort financialCases;
    @Autowired com.ticketing.payment.application.port.PaymentRequestRepositoryPort paymentRepository;
    @Autowired com.ticketing.catalog.application.port.TransferTicketUseCase transfers;
    @Autowired com.ticketing.payment.application.service.PaymentRefundApplicationService refundService;
    @Autowired org.springframework.transaction.PlatformTransactionManager txManager;
    @Autowired TestRestTemplate http;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired com.ticketing.catalog.application.port.VoidTicketUseCase voidTickets;
    @Autowired com.ticketing.checkin.application.service.OfflineAuthorityService offline;
    @Autowired com.ticketing.checkin.application.port.OfflineAuthorityPort offlinePort;
    @Autowired KafkaContainer kafka;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @SpyBean TicketQrSigner qrSigner;
    @MockBean JwtDecoder jwtDecoder;
    /** Identity is not running in this test, so its authority lookup is substituted (CurrentAuthorityFilter stays active and
     * still runs on the refund route). The double answers like Identity for an ACTIVE account with the roles of the JWT. */
    @MockBean com.ticketing.shared.security.CurrentAuthorityClient authorityClient;
    @MockBean JavaMailSender mail;

    @DynamicPropertySource
    static void fakeGateway(DynamicPropertyRegistry registry) {
        registry.add("ticketing.payment.vnpay.api-url",
                () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + "/api");
    }

    @BeforeEach
    void setupTokens() {
        when(jwtDecoder.decode(ADMIN_TOKEN)).thenReturn(token(ADMIN_TOKEN, ADMIN, "ADMIN"));
        when(jwtDecoder.decode("local-runtime-buyer")).thenReturn(token("local-runtime-buyer", BUYER, "USER"));
        when(jwtDecoder.decode("local-runtime-organizer")).thenReturn(token("local-runtime-organizer", "organizer-x@example.test", "ORGANIZER"));
        // a token that STILL says ADMIN although the account has meanwhile been demoted: Identity (current authority) says USER
        when(jwtDecoder.decode("local-runtime-demoted")).thenReturn(token("local-runtime-demoted", "demoted-admin@example.test", "ADMIN"));
        when(authorityClient.resolve(org.mockito.ArgumentMatchers.any(Jwt.class))).thenAnswer(invocation -> {
            Jwt jwt = invocation.getArgument(0);
            if ("demoted-admin@example.test".equals(jwt.getSubject())) {
                return new com.ticketing.shared.security.CurrentAuthority("ACTIVE", List.of("USER"), true);
            }
            return new com.ticketing.shared.security.CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    @AfterAll
    static void closeProvider() {
        PROVIDER.stop(0);
        PROVIDER_THREADS.shutdownNow();
    }

    private void makeDue(Order order) {
        db.update("UPDATE payment_requests SET next_query_at = now() - interval '1 second' WHERE txn_ref = ? AND reconciliation_state IN ('SCHEDULED','UNRESOLVED')", order.ref());
    }

    /** D-01 (replaces the F-04 behaviour): an expired window with no provider record is never a failure; the hold stays protected. */
    @Test
    void reconciliationNeverFailsAnExpiredPaymentTheProviderDoesNotKnowAndSettlesItWhenTheProviderLaterConfirms() {
        Order order = newOrder();
        db.update("UPDATE payment_requests SET pay_expires_at = now() - interval '10 minutes' WHERE txn_ref = ?", order.ref());
        makeDue(order);
        onlinePayment.reconcile();

        assertThat(QUERY_CALLS.get(order.ref())).isGreaterThanOrEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
        assertThat(db.queryForObject("SELECT reconciliation_state FROM payment_requests WHERE txn_ref = ?", String.class, order.ref()))
                .isEqualTo("UNRESOLVED");
        assertThat(db.queryForObject("SELECT unresolved_since IS NOT NULL AND query_attempts = 1 AND next_query_at > now() "
                + "FROM payment_requests WHERE txn_ref = ?", Boolean.class, order.ref())).isTrue();

        PAID_AT_PROVIDER.put(order.ref(), true);
        makeDue(order);
        onlinePayment.reconcile();

        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
    }

    /** A late capture after a DEFINITIVE failure (verified IPN 24/02) is still found and refunded. */
    @Test
    void reconciliationRefundsALateChargeAfterADefinitiveFailure() {
        Order order = newOrder();
        sendIpn(order, "24", "02");
        assertThat(paymentStatus(order)).isEqualTo("FAILED");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.CANCELLED));
        PAID_AT_PROVIDER.put(order.ref(), true);
        makeDue(order);

        onlinePayment.reconcile();

        // F-19 / PD-03: the obligation is durable and visible, but no provider refund command is sent without an ADMIN request
        assertThat(paymentStatus(order)).isEqualTo("REFUND_REQUIRED");
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM payment_financial_cases c JOIN payment_requests p ON p.payment_request_id = c.payment_request_id "
                + "WHERE p.txn_ref = ? AND c.case_type = 'REFUND_REQUIRED_OBLIGATION' AND c.state = 'OPEN'", Integer.class, order.ref())).isEqualTo(1);

        assertThat(post("/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund", ADMIN_TOKEN).getStatusCode().value()).isEqualTo(200);

        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.CANCELLED);
        assertThat(db.queryForObject("SELECT count(*) FROM payment_financial_cases c JOIN payment_requests p ON p.payment_request_id = c.payment_request_id "
                + "WHERE p.txn_ref = ? AND c.state <> 'CLOSED'", Integer.class, order.ref())).isZero();
    }

    @Test
    void refundWithLostAcknowledgementIsReconciledWithoutSubmittingAgain() {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        LOSE_FIRST_REFUND_ACK.put(order.ref(), true);
        String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";

        assertThat(post(path, ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(REFUNDED_AT_PROVIDER.get(order.ref())).isTrue();
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        UUID recordedId = db.queryForObject("SELECT refund_request_id FROM payment_requests WHERE txn_ref = ?",
                UUID.class, order.ref());
        assertThat(recordedId).isNotNull();
        assertThat(REFUND_REQUEST_IDS.get(order.ref())).isEqualTo(recordedId.toString().replace("-", ""));

        assertThat(post(path, ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");

        SHOW_REFUND_IN_QUERY.put(order.ref(), true);
        db.update("UPDATE payment_requests SET refund_requested_at = now() - interval '1 minute' WHERE txn_ref = ?",
                order.ref());
        onlinePayment.reconcile();

        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
        assertThat(cacheVoided(order)).isTrue();
    }

    @Test
    void concurrentRefundsWithoutATicketRowSubmitOnlyOnce() throws Exception {
        Order order = newOrder();
        // Superseded fixture (F-08): a voluntary refund now needs a verified capture and ISSUED tickets, so the order is made eligible.
        db.update("UPDATE tickets SET status = 'ISSUED' WHERE ticket_id = ?", order.ticketId());
        db.update("UPDATE payment_requests SET status = 'COMPLETED', completed_at = now(), provider_txn_no = '14000001', "
                + "provider_paid_at = '20261128080000', reconciliation_state = 'RESOLVED', next_query_at = NULL WHERE txn_ref = ?", order.ref());
        String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
        var callers = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                callers.await(5, TimeUnit.SECONDS);
                return post(path, ADMIN_TOKEN).getStatusCode().value();
            });
            var second = executor.submit(() -> {
                callers.await(5, TimeUnit.SECONDS);
                return post(path, ADMIN_TOKEN).getStatusCode().value();
            });
            assertThat(List.of(first.get(25, TimeUnit.SECONDS), second.get(25, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
    }

    @Test
    void reconciliationIssuesAPaidReservationAfterKafkaMovesTheEventToDlt() {
        Order order = newOrder();
        db.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 minute' WHERE reservation_id = ?",
                order.payment().getReservationId());
        var signerUnavailable = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (signerUnavailable.get()) {
                throw new IllegalStateException("injected QR signing outage for this fixture");
            }
            return invocation.callRealMethod();
        }).when(qrSigner).sign(argThat(claims -> claims.ticketId().equals(order.ticketId())));
        sendSuccessfulIpn(order);

        TopicPartition dlt = new TopicPartition("payment-completed.DLT", 0);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                "bootstrap.servers", kafka.getBootstrapServers(),
                "key.deserializer", "org.apache.kafka.common.serialization.StringDeserializer",
                "value.deserializer", "org.apache.kafka.common.serialization.StringDeserializer",
                "default.api.timeout.ms", "5000"))) {
            consumer.assign(List.of(dlt));
            consumer.seekToBeginning(List.of(dlt));
            await().pollInSameThread().atMost(Duration.ofSeconds(65)).until(() -> {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (record.value().contains(order.payment().getReservationId().toString())) {
                        return true;
                    }
                }
                return false;
            });
        }
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
        signerUnavailable.set(false);
        db.update("UPDATE payment_requests SET completed_at = now() - interval '2 minutes' WHERE txn_ref = ?",
                order.ref());
        expire.reconcileTicketState();
        expire.reconcileTicketState();

        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED);
        Integer issued = db.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ticket-issued'",
                Integer.class, order.ticketId().toString());
        assertThat(issued).isEqualTo(1);
    }

    @Test
    void refundRevokesTicketsAndCheckinEvenWhenKafkaListenerIsPaused() {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        var refundListener = listeners.getListenerContainers().stream()
                .filter(container -> Arrays.asList(Objects.requireNonNull(container.getContainerProperties().getTopics())).contains("payment-refunded"))
                .findFirst().orElseThrow();
        refundListener.pause();
        try {
            await().atMost(Duration.ofSeconds(15)).until(refundListener::isContainerPaused);
            var response = post("/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund", ADMIN_TOKEN);
            assertThat(response.getStatusCode().value()).isEqualTo(200);
            assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
            assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
            assertThat(cacheVoided(order)).isTrue();
            assertThat(checkin(order)).isEqualTo("TICKET_VOIDED");
        } finally {
            refundListener.resume();
        }
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> {
            assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
            assertThat(cacheVoided(order)).isTrue();
        });
    }

    @Test
    void paidRefundFromThePreviousVersionIsRejectedBeforeTheCacheIsRepaired() {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        synchronized (expire) {
            db.update("UPDATE payment_requests SET status = 'REFUNDED', refunded_at = now() WHERE txn_ref = ?", order.ref());
            assertThat(cacheVoided(order)).isFalse();
            assertThat(checkin(order)).isEqualTo("TICKET_VOIDED");
            expire.reconcileTicketState();
        }
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
        assertThat(cacheVoided(order)).isTrue();
    }

    private String checkin(Order order) {
        var ticket = tickets.getTicket(order.ticketId());
        var device = devices.registerDevice(new RegisterDeviceCommand("Recovery test gate", null, ADMIN)); // global: online scanning, no offline authority
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Device-Key", device.plaintextApiKey());
        var scan = Map.of("qrPayload", ticket.getQrPayload(), "idempotencyKey", UUID.randomUUID().toString(),
                "clientCheckinAt", Instant.now().toString());
        var result = http.exchange("/api/checkin", HttpMethod.POST, new HttpEntity<>(scan, headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).isEqualTo(200);
        return result.getBody().path("outcome").asText();
    }

    private static Jwt token(String value, String email, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(email).claim("email", email)
                .claim("roles", List.of(role)).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }

    private ResponseEntity<JsonNode> post(String path, String bearer) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearer);
        if (path.endsWith("/refund")) {
            headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
            return http.exchange(path, HttpMethod.POST, new HttpEntity<>("{\"reason\":\"IT refund\"}", headers), JsonNode.class);
        }
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
    }

    private Order newOrder() {
        var event = events.createEvent(new CreateEventCommand("Runtime fixture " + UUID.randomUUID(), "Isolated venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        var type = types.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", 5_000_000, 10,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(32))));
        // a distinct buyer per order: held PENDING payments are protected and count toward the per-account cap by design (F04-22)
        String buyer = "buyer-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        var reservation = reserve.reserveTickets(new ReserveTicketCommand(buyer, type.getTicketTypeId(), 1,
                "Fixture", buyer));
        var payment = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(buyer,
                reservation.reservationId(), null, "127.0.0.1"));
        return new Order(payment, reservation.tickets().getFirst().getTicketId(), buyer);
    }

    private void sendSuccessfulIpn(Order order) {
        sendIpn(order, "00", "00");
    }

    private void sendIpn(Order order, String responseCode, String transactionStatus) {
        assertThat(sendIpnRaw(order, responseCode, transactionStatus)).isEqualTo("00");
    }

    /** Sends a signed IPN and returns the RspCode answered to the provider. */
    private String sendIpnRaw(Order order, String responseCode, String transactionStatus) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("vnp_TxnRef", order.ref());
        params.put("vnp_TmnCode", "TMN");
        params.put("vnp_Amount", Long.toString(order.payment().getAmountCents()));
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TransactionStatus", transactionStatus);
        params.put("vnp_TransactionNo", "14000001");
        params.put("vnp_PayDate", "20261128080000");
        params.put("vnp_SecureHash", VN_SIGNER.signQuery(params));
        var path = UriComponentsBuilder.fromPath("/api/payment/vnpay/ipn");
        params.forEach(path::queryParam);
        var response = http.getForEntity(path.toUriString(), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return response.getBody().path("RspCode").asText();
    }

    private String paymentStatus(Order order) {
        return db.queryForObject("SELECT status FROM payment_requests WHERE txn_ref = ?", String.class, order.ref());
    }

    private TicketStatus ticketStatus(Order order) {
        return tickets.getTicket(order.ticketId()).getStatus();
    }

    private boolean cacheVoided(Order order) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM voided_tickets WHERE ticket_id = ?)",
                Boolean.class, order.ticketId()));
    }

    private static HttpServer startProvider() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(PROVIDER_THREADS);
            server.createContext("/api", exchange -> {
                try (exchange) {
                    var request = JSON.readTree(exchange.getRequestBody());
                    String command = request.path("vnp_Command").asText();
                    String ref = request.path("vnp_TxnRef").asText();
                    boolean query = "querydr".equals(command);
                    Map<String, String> response = new LinkedHashMap<>();
                    response.put("vnp_TxnRef", ref);
                    response.put("vnp_Command", command);
                    response.put("vnp_TmnCode", request.path("vnp_TmnCode").asText());
                    response.put("vnp_Amount", request.path("vnp_Amount").asText());
                    response.put("vnp_TransactionNo", "14000001");
                    response.put("vnp_PayDate", "20261128080000");
                    boolean confirmedRefund = query && SHOW_REFUND_IN_QUERY.containsKey(ref);
                    response.put("vnp_TransactionType", !query || confirmedRefund ? "02" : "01");
                    response.put("vnp_TransactionStatus", "00");
                    boolean slowBody = false;
                    if (query) {
                        QUERY_CALLS.merge(ref, 1, Integer::sum);
                        if (confirmedRefund) {
                            response.put("vnp_ResponseCode", "00");
                            response.put("vnp_Message", "Refund confirmed");
                            response.put("vnp_Amount", "5000000");
                        } else {
                            response.put("vnp_ResponseCode", PAID_AT_PROVIDER.containsKey(ref) || QUERY_STATUS.containsKey(ref) ? "00" : "91");
                            if (QUERY_STATUS.containsKey(ref)) {
                                response.put("vnp_TransactionStatus", QUERY_STATUS.get(ref));
                            }
                            response.put("vnp_Message", PAID_AT_PROVIDER.containsKey(ref) ? "Paid" : "Not found yet");
                            response.put("vnp_Amount", "5000000");
                        }
                    } else {
                        int attempt = REFUND_CALLS.merge(ref, 1, Integer::sum);
                        REFUND_REQUEST_IDS.put(ref, request.path("vnp_RequestId").asText());
                        REFUNDED_AT_PROVIDER.put(ref, true);
                        slowBody = LOSE_FIRST_REFUND_ACK.containsKey(ref) && attempt == 1;
                        boolean rejectRefund = REJECT_REFUND.containsKey(ref);
                        response.put("vnp_ResponseCode", rejectRefund ? "95" : attempt == 1 ? "00" : "94");
                        response.put("vnp_Message", rejectRefund ? "Refund refused" : attempt == 1 ? "Refund finished" : "Refund already submitted");
                    }
                    response.put("vnp_SecureHash", VN_SIGNER.signPipe(response, query ? QUERY_RESPONSE : RESPONSE));
                    byte[] body = JSON.writeValueAsBytes(response);
                    exchange.sendResponseHeaders(200, body.length);
                    if (slowBody) {
                        exchange.getResponseBody().write(body[0]);
                        exchange.getResponseBody().flush();
                        Thread.sleep(17_000);
                        exchange.getResponseBody().write(body, 1, body.length - 1);
                    } else {
                        exchange.getResponseBody().write(body);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- BATCH-05 integrity evidence (SUP-* / TC-PAY-* mapped in docs/qa/batch-05/implementation-evidence.md) ----

    private int openCases(Order order, String type) {
        return db.queryForObject("SELECT count(*) FROM payment_financial_cases c JOIN payment_requests p ON p.payment_request_id = c.payment_request_id "
                + "WHERE p.txn_ref = ? AND c.case_type = ? AND c.state <> 'CLOSED'", Integer.class, order.ref(), type);
    }

    private ResponseEntity<JsonNode> signedIpn(Order order, Map<String, String> overrides) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("vnp_TxnRef", order.ref());
        params.put("vnp_TmnCode", "TMN");
        params.put("vnp_Amount", Long.toString(order.payment().getAmountCents()));
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_TransactionStatus", "00");
        params.put("vnp_TransactionNo", "14000002");
        params.put("vnp_PayDate", "20261128080000");
        params.putAll(overrides);
        params.put("vnp_SecureHash", VN_SIGNER.signQuery(params));
        var path = UriComponentsBuilder.fromPath("/api/payment/vnpay/ipn");
        params.forEach(path::queryParam);
        return http.getForEntity(path.toUriString(), JsonNode.class);
    }

    @Test
    void aValidlySignedCallbackForAnotherMerchantChangesNothing() {
        Order order = newOrder();
        var response = signedIpn(order, Map.of("vnp_TmnCode", "OTHERMERCHANT"));
        assertThat(response.getBody().path("RspCode").asText()).isEqualTo("97");
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(db.queryForObject("SELECT count(*) FROM payment_provider_events e JOIN payment_requests p ON p.payment_request_id = e.payment_request_id WHERE p.txn_ref = ?",
                Integer.class, order.ref())).isZero();
    }

    @Test
    void aVerifiedSuccessWithAnotherAmountOpensOneHighCaseAndNeverCompletesOrFails() {
        Order order = newOrder();
        long other = order.payment().getAmountCents() + 100;
        for (int i = 0; i < 3; i++) { // VNPay retries; the case is deduplicated
            assertThat(signedIpn(order, Map.of("vnp_Amount", Long.toString(other))).getBody().path("RspCode").asText()).isEqualTo("04");
        }
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(openCases(order, "AMOUNT_MISMATCH_CAPTURED")).isEqualTo(1);
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
    }

    @Test
    void transactionStatus04And07KeepTheHoldAndRaiseAHighAlertWhileConflictingCodesStayUnresolved() {
        Order order = newOrder();
        assertThat(signedIpn(order, Map.of("vnp_ResponseCode", "24", "vnp_TransactionStatus", "04")).getBody().path("RspCode").asText()).isEqualTo("99");
        assertThat(signedIpn(order, Map.of("vnp_ResponseCode", "07", "vnp_TransactionStatus", "07")).getBody().path("RspCode").asText()).isEqualTo("99");
        assertThat(signedIpn(order, Map.of("vnp_ResponseCode", "00", "vnp_TransactionStatus", "02")).getBody().path("RspCode").asText()).isEqualTo("99");
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
        assertThat(openCases(order, "POSSIBLE_CAPTURE_AMBIGUOUS")).isEqualTo(1);
        assertThat(db.queryForObject("SELECT severity FROM payment_financial_cases c JOIN payment_requests p ON p.payment_request_id = c.payment_request_id WHERE p.txn_ref = ?",
                String.class, order.ref())).isEqualTo("HIGH");
        assertThat(db.queryForObject("SELECT count(*) FROM payment_provider_events e JOIN payment_requests p ON p.payment_request_id = e.payment_request_id WHERE p.txn_ref = ?",
                Integer.class, order.ref())).isEqualTo(3);
    }

    @Test
    void querydrStatus04And07NeverFailAPaymentAndOpenOneCase() {
        for (String status : new String[]{"04", "07"}) {
            Order order = newOrder();
            QUERY_STATUS.put(order.ref(), status);
            makeDue(order);
            onlinePayment.reconcile();
            makeDue(order);
            onlinePayment.reconcile();
            assertThat(paymentStatus(order)).isEqualTo("PENDING");
            assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
            assertThat(openCases(order, "POSSIBLE_CAPTURE_AMBIGUOUS")).isEqualTo(1);
        }
    }

    @Test
    void anUnresolvedCollectionRaisesOneDurableAlertAfterFiveMinutesAndStaysProtected() {
        Order order = newOrder();
        db.update("UPDATE payment_requests SET pay_expires_at = now() - interval '1 minute' WHERE txn_ref = ?", order.ref());
        makeDue(order);
        onlinePayment.reconcile();
        assertThat(openCases(order, "UNRESOLVED_COLLECTION")).isZero(); // not yet 5 minutes
        db.update("UPDATE payment_requests SET unresolved_since = now() - interval '6 minutes' WHERE txn_ref = ?", order.ref());
        makeDue(order);
        onlinePayment.reconcile();
        makeDue(order);
        onlinePayment.reconcile();
        assertThat(openCases(order, "UNRESOLVED_COLLECTION")).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
        // the expiry sweep never releases a PENDING payment's hold
        db.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 hour' WHERE ticket_id = ?", order.ticketId());
        expire.reconcileTicketState();
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
    }

    @Test
    void anAbandonedClaimIsRecoveredAndTwoWorkersClaimDisjointRows() {
        Order a = newOrder();
        Order b = newOrder();
        db.update("UPDATE payment_requests SET reconciliation_state = 'CLAIMED', claimed_by = 'crashed-worker', claim_expires_at = now() - interval '1 minute', "
                + "next_query_at = now() - interval '1 hour' WHERE txn_ref = ?", a.ref());
        makeDue(b);
        var tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
        tx.executeWithoutResult(first -> {
            var firstBatch = paymentRepository.claimDueReconciliations(java.time.Instant.now(), 1, "worker-1", java.time.Instant.now().plusSeconds(120));
            assertThat(firstBatch).hasSize(1);
            var otherTx = new org.springframework.transaction.support.TransactionTemplate(txManager);
            otherTx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            otherTx.executeWithoutResult(second -> {
                var secondBatch = paymentRepository.claimDueReconciliations(java.time.Instant.now(), 50, "worker-2", java.time.Instant.now().plusSeconds(120));
                assertThat(secondBatch).extracting(p -> p.getTxnRef()).doesNotContain(firstBatch.get(0).getTxnRef());
            });
        });
        // the crashed worker's expired claim is processed again by a normal run
        db.update("UPDATE payment_requests SET reconciliation_state = 'CLAIMED', claimed_by = 'crashed-worker', claim_expires_at = now() - interval '1 minute' WHERE txn_ref = ?", a.ref());
        int before = QUERY_CALLS.getOrDefault(a.ref(), 0);
        onlinePayment.reconcile();
        assertThat(QUERY_CALLS.getOrDefault(a.ref(), 0)).isGreaterThan(before);
        assertThat(db.queryForObject("SELECT claimed_by IS NULL FROM payment_requests WHERE txn_ref = ?", Boolean.class, a.ref())).isTrue();
    }

    @Test
    void financialCasesAreDeduplicatedPerPaymentTypeAndKeyAndDispositionsAreAppendOnly() {
        Order order = newOrder();
        var draft = new com.ticketing.payment.application.port.FinancialCasePort.CaseDraft(order.payment().getPaymentRequestId(),
                order.payment().getReservationId(), "UNRESOLVED_COLLECTION", "-", "HIGH", "VNPAY_SANDBOX", "test");
        assertThat(financialCases.open(draft)).isTrue();
        assertThat(financialCases.open(draft)).isFalse();
        var other = new com.ticketing.payment.application.port.FinancialCasePort.CaseDraft(order.payment().getPaymentRequestId(),
                order.payment().getReservationId(), "AMOUNT_MISMATCH_CAPTURED", "txn-1", "HIGH", "VNPAY_SANDBOX", "test");
        assertThat(financialCases.open(other)).isTrue(); // a separate legitimate anomaly
        var id = financialCases.findForPayment(order.payment().getPaymentRequestId()).getFirst().caseId();
        assertThat(financialCases.acknowledge(id, ADMIN, "seen")).isTrue();
        assertThat(financialCases.acknowledge(id, ADMIN, "seen again")).isFalse(); // idempotent
        assertThat(financialCases.dispositions(id)).extracting(d -> d.action()).containsExactly("SYSTEM_OPENED", "ACKNOWLEDGE");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> db.update("UPDATE payment_dispositions SET reason = 'edit'"))
                .hasMessageContaining("append-only");
    }

    @Test
    void refundNeedsAReasonAndRefusesWindowUsedTicketsAndNonVnpayPayments() {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(ADMIN_TOKEN);
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        for (String body : new String[]{"{}", "{\"reason\":\"   \"}", "{\"reason\":\"" + "x".repeat(501) + "\"}", ""}) {
            assertThat(http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class).getStatusCode().value()).isEqualTo(400);
        }
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();

        // inside the 24 h cut-off: refused before any provider command
        db.update("UPDATE events SET starts_at = now() + interval '2 hours' WHERE event_id = (SELECT event_id FROM tickets WHERE ticket_id = ?)", order.ticketId());
        assertThat(post(path, ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(db.queryForObject("SELECT refund_state FROM payment_requests WHERE txn_ref = ?", String.class, order.ref())).isEqualTo("NONE");
        // the boundary is inclusive: exactly 24 h before is still allowed -> move just outside the cut-off to check eligibility again
        db.update("UPDATE events SET starts_at = now() + interval '30 days' WHERE event_id = (SELECT event_id FROM tickets WHERE ticket_id = ?)", order.ticketId());

        // a ticket that already entered blocks a voluntary refund
        db.update("INSERT INTO checkin_records(ticket_id,event_id,idempotency_key,server_received_at,outcome) "
                + "SELECT ticket_id,event_id,gen_random_uuid(),now(),'ACCEPTED' FROM tickets WHERE ticket_id = ?", order.ticketId());
        assertThat(post(path, ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", Integer.class, order.ticketId())).isZero();
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
    }

    @Test
    void aMockPaymentIsNeverRefundedThroughTheProvider() {
        Order order = newOrder();
        // replace the VNPAY row by a legacy-shaped MOCK row for the same reservation (environment attribution is immutable by trigger)
        db.update("DELETE FROM payment_requests WHERE payment_request_id = ?", order.payment().getPaymentRequestId());
        db.update("INSERT INTO payment_requests(payment_request_id, reservation_id, amount_cents, status, completed_at, provider, provider_environment) "
                + "VALUES (?, ?, 5000000, 'COMPLETED', now(), 'MOCK', 'MOCK_SIMULATED')", order.payment().getPaymentRequestId(), order.payment().getReservationId());
        String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
        assertThat(post(path, ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE payment_request_id = ?", String.class, order.payment().getPaymentRequestId()))
                .isEqualTo("COMPLETED");
    }

    /** DEC-B06-05 / F6-07: a voluntary refund considers the whole payment obligation, never just the current leaf ticket. */
    @Test
    void aVoluntaryRefundIsRefusedOnceAnyTicketOfTheOrderWasTransferredAndNothingIsSubmittedToTheProvider() {
        Order order = issuedOrder();
        var first = transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), order.buyer(), "holder1@example.test", "Holder 1"));
        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("after the first transfer (payer != holder)").isEqualTo(409);
        transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(first.getTicketId(), "holder1@example.test", "holder2@example.test", "Holder 2"));
        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("after the second transfer").isEqualTo(409);
        // an unused current replacement and an ACCEPTED admission inside the lineage change nothing: still no voluntary refund
        db.update("INSERT INTO checkin_records(ticket_id,event_id,idempotency_key,server_received_at,outcome) "
                + "SELECT ticket_id,event_id,gen_random_uuid(),now(),'ACCEPTED' FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", order.ticketId());
        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("accepted admission in the lineage").isEqualTo(409);
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(refundState(order)).isEqualTo("NONE");
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        assertThat(db.queryForObject("SELECT count(*) FROM voided_tickets WHERE reason = 'refund pending' AND ticket_id IN (SELECT ticket_id FROM tickets WHERE root_ticket_id = ?)", Integer.class, order.ticketId())).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'REFUNDED'", Integer.class, order.ticketId())).isZero();
    }

    @Test
    void aMixedOrderWithOneTransferredTicketIsNotVoluntarilyRefundable() {
        var event = events.createEvent(new CreateEventCommand("Mixed fixture " + UUID.randomUUID(), "Isolated venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        var type = types.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", 5_000_000, 10,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(32))));
        String buyer = "mixed-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        var reservation = reserve.reserveTickets(new ReserveTicketCommand(buyer, type.getTicketTypeId(), 2, "Fixture", buyer));
        var payment = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(buyer, reservation.reservationId(), null, "127.0.0.1"));
        Order order = new Order(payment, reservation.tickets().getFirst().getTicketId(), buyer);
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(db.queryForObject(
                "SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", Integer.class, reservation.reservationId())).isEqualTo(2));
        transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), buyer, "holder@example.test", "Holder"));
        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", Integer.class, reservation.reservationId())).isEqualTo(2);
    }

    @Test
    void eventCancellationStillEntitlesTheBuyerToARefundAfterATransfer() {
        Order order = issuedOrder();
        transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), order.buyer(), "holder@example.test", "Holder"));
        UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));
        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("mandatory obligation is not blocked by the voluntary rule").isEqualTo(200);
        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", Integer.class, order.ticketId())).isZero();
    }

    // TC-RF-11: a definitive provider rejection (code 95, Provider Simulator) releases the refund HOLD only
    @Test
    void aDefinitiveProviderRejectionReleasesTheRefundHoldOnlyAndLeavesTheOrderIntact() {
        Order order = issuedOrder();
        UUID typeId = db.queryForObject("SELECT ticket_type_id FROM tickets WHERE ticket_id = ?", UUID.class, order.ticketId());
        int issuedBefore = db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId);
        REJECT_REFUND.put(order.ref(), true);

        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);

        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(refundState(order)).isEqualTo("REJECTED");
        assertThat(paymentStatus(order)).as("payment stays COMPLETED: no money moved").isEqualTo("COMPLETED");
        assertThat(ticketStatus(order)).as("the ticket itself is untouched").isEqualTo(TicketStatus.ISSUED);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId)).isEqualTo(issuedBefore);
        assertThat(cacheVoided(order)).as("the refund hold is lifted").isFalse();
        assertThat(openCases(order, "REFUND_REJECTED")).isEqualTo(1);
        assertThat(checkin(order)).as("the ticket can be scanned again").isEqualTo("ACCEPTED");
    }

    // TC-RF-05 / TC-RF-TR-03: refund after a transfer targets the ORIGINAL payment, uses the CURRENT ticket, keeps history, does not restore quota
    @Test
    void aRefundAfterATransferTargetsTheOriginalPaymentUsesTheCurrentTicketKeepsHistoryAndRestoresNoQuota() {
        Order order = issuedOrder();
        UUID typeId = db.queryForObject("SELECT ticket_type_id FROM tickets WHERE ticket_id = ?", UUID.class, order.ticketId());
        var created = transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), order.buyer(), "holder@example.test", "Holder"));
        UUID current = created.getTicketId();
        int issuedBefore = db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId);
        String ownerBefore = db.queryForObject("SELECT owner_email FROM tickets WHERE ticket_id = ?", String.class, order.ticketId());
        UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));

        assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(200);

        assertThat(REFUND_CALLS.get(order.ref())).as("one provider command, for the original payment's reference").isEqualTo(1);
        assertThat(db.queryForObject("SELECT payment_request_id FROM payment_requests WHERE txn_ref = ?", UUID.class, order.ref()))
                .as("payment id unchanged").isEqualTo(order.payment().getPaymentRequestId());
        assertThat(db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id = ?", Integer.class, order.payment().getReservationId()))
                .as("no second payment was created for the holder").isEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, current)).isEqualTo("REFUNDED");
        assertThat(db.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, order.ticketId())).as("history intact").isEqualTo("TRANSFERRED");
        assertThat(db.queryForObject("SELECT owner_email FROM tickets WHERE ticket_id = ?", String.class, order.ticketId())).isEqualTo(ownerBefore);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId)).as("quota not restored").isEqualTo(issuedBefore);
    }

    // TC-EC-06: cancelling the event while a refund claim is pending preserves the claim exactly
    @Test
    void aCancellationWithAPendingRefundClaimPreservesTheClaimAndOpensTheObligationOnce() {
        Order order = issuedOrder();
        UUID refundRequestId = UUID.randomUUID();
        db.update("UPDATE payment_requests SET refund_request_id = ?, refund_state = 'UNCONFIRMED', refund_kind = 'VOLUNTARY', refund_requested_at = now(), "
                + "refund_requested_by = 'admin@example.test', refund_reason = 'customer request' WHERE txn_ref = ?", refundRequestId, order.ref());
        String claim = "SELECT concat_ws('|',refund_request_id,refund_state,refund_kind,refund_requested_by,refund_reason,status) FROM payment_requests WHERE txn_ref = ?";
        String before = db.queryForObject(claim, String.class, order.ref());
        UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
        for (int i = 0; i < 2; i++) { // the second call is the idempotent retry
            updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                    com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));
        }
        assertThat(db.queryForObject(claim, String.class, order.ref())).as("the claim is untouched").isEqualTo(before);
        assertThat(openCases(order, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
    }

    // TC-EC-07: an unresolved VNPay payment (the protected-payment shape: PENDING, VNPAY_SANDBOX) is untouched by a cancellation
    @Test
    void aCancellationLeavesAnUnresolvedVnpayPaymentAndItsProtectedHoldUntouched() {
        Order order = newOrder();
        UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
        String shape = "SELECT concat_ws('|',status,amount_cents,provider,provider_environment,refund_state,reconciliation_state) FROM payment_requests WHERE txn_ref = ?";
        String before = db.queryForObject(shape, String.class, order.ref());
        UUID typeId = db.queryForObject("SELECT ticket_type_id FROM tickets WHERE ticket_id = ?", UUID.class, order.ticketId());
        int reservedBefore = db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId);

        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));
        expire.expireStaleReservations();

        assertThat(db.queryForObject(shape, String.class, order.ref())).isEqualTo(before);
        assertThat(ticketStatus(order)).as("protected hold not released").isEqualTo(TicketStatus.RESERVED);
        assertThat(db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId)).isEqualTo(reservedBefore);
        assertThat(openCases(order, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isZero();
    }

    // ---------------------------------------------------------------------------------------------------------------------------
    // Section 8 (BATCH-06 final closure): randomised-order races, N >= 25 rounds where the TC requires it. No thread is required to win.
    // ---------------------------------------------------------------------------------------------------------------------------

    private static void jitter() {
        try {
            Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(0, 4), java.util.concurrent.ThreadLocalRandom.current().nextInt(0, 999_999));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // TC-CONC-TR-RF-01: transfer x refund claim
    @Test
    void aTransferRacingARefundClaimHasExactlyOneWinnerEveryRoundAndTheLedgerStaysConsistent() throws Exception {
        int transferWon = 0, refundWon = 0;
        for (int round = 0; round < 25; round++) {
            Order order = issuedOrder();
            boolean transferFirst = java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
            CyclicBarrier barrier = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var transfer = pool.submit(() -> {
                    barrier.await();
                    if (!transferFirst) jitter();
                    try {
                        transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), order.buyer(),
                                "winner-" + UUID.randomUUID() + "@example.test", "W"));
                        return "OK";
                    } catch (com.ticketing.catalog.domain.exception.TicketNotTransferableException e) {
                        return e.getCode();
                    }
                });
                var refund = pool.submit(() -> {
                    barrier.await();
                    if (transferFirst) jitter();
                    return post(refundPath(order), ADMIN_TOKEN).getStatusCode().value();
                });
                String transferOutcome = transfer.get(60, TimeUnit.SECONDS);
                int refundStatus = refund.get(90, TimeUnit.SECONDS);
                long successors = db.queryForObject("SELECT count(*) FROM tickets WHERE transferred_from = ?", Long.class, order.ticketId());
                if ("OK".equals(transferOutcome)) {
                    transferWon++;
                    assertThat(refundStatus).as("round %d: transfer won, so the voluntary refund is refused", round).isEqualTo(409);
                    assertThat(successors).isEqualTo(1);
                    assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
                    assertThat(refundState(order)).isEqualTo("NONE");
                    assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).as("no provider command after a transfer").isZero();
                } else {
                    refundWon++;
                    assertThat(transferOutcome).as("round %d: refund won, so the transfer is refused", round)
                            .isIn("REFUND_IN_PROGRESS", "NOT_ISSUED");
                    assertThat(refundStatus).isEqualTo(200);
                    assertThat(successors).as("no successor ticket exists").isZero();
                    assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
                    assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
                }
                assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", Long.class, order.ticketId()))
                        .as("at most one valid ticket per lineage").isLessThanOrEqualTo(1);
            }
        }
        System.out.println("transfer-vs-refund transferWon=" + transferWon + " refundWon=" + refundWon);
    }

    // TC-CONC-VO-RF (void x refund)
    @Test
    void anAdminVoidRacingARefundClaimHasExactlyOneWinnerEveryRound() throws Exception {
        int voidWon = 0, refundWon = 0;
        for (int round = 0; round < 15; round++) {
            Order order = issuedOrder();
            boolean voidFirst = java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
            CyclicBarrier barrier = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var voided = pool.submit(() -> {
                    barrier.await();
                    if (!voidFirst) jitter();
                    try {
                        voidTickets.voidTicket(new com.ticketing.catalog.application.port.VoidTicketCommand(order.ticketId(),
                                com.ticketing.catalog.domain.model.TicketStatus.VOID, "race", ADMIN));
                        return "OK";
                    } catch (RuntimeException e) {
                        return "REFUSED";
                    }
                });
                var refund = pool.submit(() -> {
                    barrier.await();
                    if (voidFirst) jitter();
                    return post(refundPath(order), ADMIN_TOKEN).getStatusCode().value();
                });
                String voidOutcome = voided.get(60, TimeUnit.SECONDS);
                int refundStatus = refund.get(90, TimeUnit.SECONDS);
                if ("OK".equals(voidOutcome)) {
                    voidWon++;
                    assertThat(refundStatus).as("round %d void won", round).isEqualTo(409);
                    assertThat(ticketStatus(order)).isEqualTo(TicketStatus.VOID);
                    assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
                    assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
                } else {
                    refundWon++;
                    assertThat(refundStatus).as("round %d refund won", round).isEqualTo(200);
                    assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
                    assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
                }
            }
        }
        System.out.println("void-vs-refund voidWon=" + voidWon + " refundWon=" + refundWon);

        // both serialisation orders, deterministically (the in-process void usually beats an HTTP refund in the race above)
        Order voidFirst = issuedOrder();
        voidTickets.voidTicket(new com.ticketing.catalog.application.port.VoidTicketCommand(voidFirst.ticketId(), com.ticketing.catalog.domain.model.TicketStatus.VOID, "order 1", ADMIN));
        assertThat(post(refundPath(voidFirst), ADMIN_TOKEN).getStatusCode().value()).as("void committed first: refund refused").isEqualTo(409);
        assertThat(REFUND_CALLS.getOrDefault(voidFirst.ref(), 0)).isZero();
        assertThat(paymentStatus(voidFirst)).isEqualTo("COMPLETED");

        Order refundFirst = issuedOrder();
        assertThat(post(refundPath(refundFirst), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(200);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> voidTickets.voidTicket(new com.ticketing.catalog.application.port.VoidTicketCommand(
                refundFirst.ticketId(), com.ticketing.catalog.domain.model.TicketStatus.VOID, "order 2", ADMIN))).isInstanceOf(RuntimeException.class);
        assertThat(ticketStatus(refundFirst)).as("refund committed first: the ticket stays REFUNDED").isEqualTo(TicketStatus.REFUNDED);
        assertThat(paymentStatus(refundFirst)).isEqualTo("REFUNDED");
    }

    // TC-CONC-FC-ST-01: a financial-case disposition racing a late settlement of the same payment
    @Test
    void aCaseDispositionRacingALateSettlementNeverLeavesAnOpenCaseOnASettledPaymentAndStaysAppendOnly() throws Exception {
        int dispositionFirst = 0, settlementFirst = 0;
        for (int round = 0; round < 25; round++) {
            Order order = newOrder();
            assertThat(sendIpnRaw(order, "00", "07")).isEqualTo("99");              // possible capture: opens the case, payment still PENDING
            String caseId = db.queryForObject("SELECT c.case_id::text FROM payment_financial_cases c JOIN payment_requests p USING (payment_request_id) "
                    + "WHERE p.txn_ref = ? AND c.case_type = 'POSSIBLE_CAPTURE_AMBIGUOUS'", String.class, order.ref());
            boolean dispositionStarts = java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
            CyclicBarrier barrier = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var disposition = pool.submit(() -> {
                    barrier.await();
                    if (!dispositionStarts) jitter();
                    return call(HttpMethod.POST, "/api/admin/payments/financial-cases/" + caseId + "/dispositions", ADMIN_TOKEN,
                            "{\"action\":\"RECORD_ACTION\",\"reason\":\"contacted provider (race " + UUID.randomUUID() + ")\"}").getStatusCode().value();
                });
                var settlement = pool.submit(() -> {
                    barrier.await();
                    if (dispositionStarts) jitter();
                    return sendIpnRaw(order, "00", "00");
                });
                int dispositionStatus = disposition.get(60, TimeUnit.SECONDS);
                String rsp = settlement.get(60, TimeUnit.SECONDS);
                assertThat(rsp).as("round %d settlement answered", round).isEqualTo("00");
                assertThat(dispositionStatus).as("round %d: recorded before the settlement, or refused because the case was already closed", round).isIn(200, 409);
                if (dispositionStatus == 200) dispositionFirst++; else settlementFirst++;
            }
            await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
            assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
            assertThat(db.queryForObject("SELECT state || '/' || coalesce(close_reason,'') FROM payment_financial_cases WHERE case_id = ?::uuid", String.class, caseId))
                    .as("the late settlement closes the case, whatever the order").isEqualTo("CLOSED/PROVIDER_CONFIRMED");
            // append-only chain: each disposition starts from the state the previous one produced
            var chain = db.queryForList("SELECT previous_state, new_state FROM payment_dispositions WHERE case_id = ?::uuid ORDER BY disposition_id", caseId);
            String expectedPrevious = null;
            for (var d : chain) {
                if (expectedPrevious != null) {
                    assertThat(d.get("previous_state")).as("round %d chain continuity", round).isEqualTo(expectedPrevious);
                }
                expectedPrevious = (String) d.get("new_state");
            }
            assertThat(expectedPrevious).isEqualTo("CLOSED");
            assertThat(db.queryForObject("SELECT count(*) FROM payment_requests WHERE txn_ref = ? AND refund_request_id IS NOT NULL", Long.class, order.ref())).isZero();
        }
        System.out.println("case-disposition-vs-settlement dispositionFirst=" + dispositionFirst + " settlementFirst=" + settlementFirst);
    }

    // TC-CONC-LO-01 (refund claim path): the claim takes the reservation anchor, then the payment row, then the per-ticket advisory lock
    @Test
    void theRefundClaimAcquiresGateEventReservationPaymentThenTheTicketAdvisoryLockInTheApprovedOrder() throws Exception {
        var probe = new com.ticketing.support.LockOrderProbe(dataSource);
        var sequence = List.of("G", "L1", "L2", "L5", "L6"); // BATCH-08 D-B08-18: the claim takes the gate (shared) and the event row before the reservation anchor
        var results = new java.util.ArrayList<com.ticketing.support.LockOrderProbe.Result>();
        for (String level : sequence) {
            Order order = issuedOrder();
            UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
            UUID typeId = db.queryForObject("SELECT ticket_type_id FROM tickets WHERE ticket_id = ?", UUID.class, order.ticketId());
            var ctx = new com.ticketing.support.LockOrderProbe.Ctx(eventId, order.payment().getReservationId(), order.ticketId(), typeId,
                    order.payment().getPaymentRequestId(), null);
            var result = probe.probe("refund-claim", ctx, level, () -> refundService.refund(order.payment().getPaymentRequestId(), ADMIN, "lock-order probe"));
            results.add(result);
            assertThat(new java.util.LinkedHashSet<>(result.heldByPath())).as("refund claim parked at %s", level)
                    .isEqualTo(com.ticketing.support.LockOrderProbe.before(sequence, level));
            assertThat(com.ticketing.support.LockOrderProbe.monotone(new java.util.LinkedHashSet<>(result.heldByPath()), level)).isTrue();
            assertThat(result.outcome()).isEqualTo("COMPLETED");
            assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        }
        probe.write(java.nio.file.Path.of("target", "lock-evidence", "refund-claim.json"), results);
    }

    // BATCH-08 D-B08-18 / GAP-2: the refund claim holds the event admission gate SHARED, offline activation/snapshot holds it EXCLUSIVE.
    // Production services on PostgreSQL; the order is established by observing lock waits, never by sleeping.
    private Order issuedOrderWithValidFrom(Instant validFrom) {
        var event = events.createEvent(new CreateEventCommand("B08 fixture " + UUID.randomUUID(), "Isolated venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        db.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", event.getEventId());
        var type = types.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", 5_000_000, 10, validFrom, Instant.now().plus(Duration.ofDays(32))));
        String buyer = "buyer-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        var reservation = reserve.reserveTickets(new ReserveTicketCommand(buyer, type.getTicketTypeId(), 1, "Fixture", buyer));
        var payment = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(buyer, reservation.reservationId(), null, "127.0.0.1"));
        Order order = new Order(payment, reservation.tickets().getFirst().getTicketId(), buyer);
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        return order;
    }

    private boolean gateWaiter() {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_locks WHERE locktype = 'advisory' AND classid = ? AND NOT granted)", Boolean.class, 0x0B03_0001));
    }

    @Test
    void refundClaimInFlightAndOfflineActivationSerialiseInBothOrders() throws Exception {
        var pool = Executors.newCachedThreadPool();
        try {
            // ---- claim FIRST: parked at the payment row (L5) after it took G shared, L1 and L2; activation must wait at G and then see the hold
            Order a = issuedOrderWithValidFrom(Instant.now().plus(Duration.ofDays(5)));
            UUID eventA = tickets.getTicket(a.ticketId()).getEventId();
            UUID designationA = offline.designate(eventA, devices.registerDevice(new RegisterDeviceCommand("gate A", eventA, ADMIN)).device().getDeviceId(), ADMIN).designationId();
            try (var hold = dataSource.getConnection()) {
                hold.setAutoCommit(false);
                try (var st = hold.prepareStatement("SELECT 1 FROM payment_requests WHERE payment_request_id = ? FOR UPDATE")) { st.setObject(1, a.payment().getPaymentRequestId()); st.execute(); }
                var claim = pool.submit(() -> refundService.refund(a.payment().getPaymentRequestId(), ADMIN, "b08 order test"));
                await().atMost(Duration.ofSeconds(30)).until(() -> Boolean.TRUE.equals(db.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE '%payment_requests%' AND pid <> pg_backend_pid())", Boolean.class)));
                var activation = pool.submit(() -> offline.activate(designationA));
                await().atMost(Duration.ofSeconds(30)).until(this::gateWaiter);
                assertThat(activation.isDone()).as("activation waits for the in-flight claim").isFalse();
                hold.commit();
                assertThat(claim.get(60, java.util.concurrent.TimeUnit.SECONDS).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
                assertThat(activation.get(60, java.util.concurrent.TimeUnit.SECONDS).deniedTicketIds()).as("snapshot cut after the committed hold").contains(a.ticketId());
            }
            // ---- activation FIRST: it holds G exclusive; the claim waits, then succeeds (window still closed); v1 lacks it, a refresh has it
            Order b = issuedOrderWithValidFrom(Instant.now().plus(Duration.ofDays(5)));
            UUID eventB = tickets.getTicket(b.ticketId()).getEventId();
            UUID designationB = offline.designate(eventB, devices.registerDevice(new RegisterDeviceCommand("gate B", eventB, ADMIN)).device().getDeviceId(), ADMIN).designationId();
            var holding = new java.util.concurrent.CountDownLatch(1);
            var release = new java.util.concurrent.CountDownLatch(1);
            var activation = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(txManager).executeWithoutResult(s -> {
                offline.activate(designationB);
                holding.countDown();
                try { release.await(60, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }));
            assertThat(holding.await(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var claim = pool.submit(() -> refundService.refund(b.payment().getPaymentRequestId(), ADMIN, "b08 order test"));
            await().atMost(Duration.ofSeconds(30)).until(this::gateWaiter);
            assertThat(claim.isDone()).as("the claim waits for the activation transaction").isFalse();
            assertThat(refundState(b)).as("nothing claimed while the gate is held exclusively").isIn((Object) null, "NONE");
            release.countDown();
            activation.get(60, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(claim.get(60, java.util.concurrent.TimeUnit.SECONDS).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
            assertThat(offlinePort.latestSnapshot(designationB).orElseThrow().deniedTicketIds()).doesNotContain(b.ticketId());
            assertThat(offline.refreshSnapshot(designationB).deniedTicketIds()).contains(b.ticketId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anOpenWindowTicketOfAnEventWithADeviceStillCannotBeRefundedVoluntarily() {
        Order open = issuedOrderWithValidFrom(Instant.now().minusSeconds(60));
        UUID event = tickets.getTicket(open.ticketId()).getEventId();
        devices.registerDevice(new RegisterDeviceCommand("gate open", event, ADMIN));
        assertThatThrownBy(() -> refundService.refund(open.payment().getPaymentRequestId(), ADMIN, "b08 D-15"))
                .isInstanceOf(com.ticketing.payment.domain.exception.PaymentNotRefundableException.class).hasMessageContaining("Offline gate admission");
        assertThat(ticketStatus(open)).isEqualTo(TicketStatus.ISSUED);
        assertThat(cacheVoided(open)).isFalse();
    }

    // ---------------------------------------------------------------------------------------------------------------------------
    // Section 9: the Backend financial administration routes over real HTTP (JWT + current authority), never the controller source alone
    // ---------------------------------------------------------------------------------------------------------------------------
    @Test
    void theAdminFinancialRoutesRequireAnAdminWhoIsStillAnAdminAndNeverFabricateARefund() {
        Order order = newOrder();                                            // the protected-payment shape: VNPAY, PENDING, hold RESERVED
        assertThat(sendIpnRaw(order, "00", "07")).isEqualTo("99");
        String paymentId = order.payment().getPaymentRequestId().toString();
        String reservationId = order.payment().getReservationId().toString();
        String caseId = db.queryForObject("SELECT c.case_id::text FROM payment_financial_cases c WHERE c.payment_request_id = ?::uuid AND c.case_type = 'POSSIBLE_CAPTURE_AMBIGUOUS'",
                String.class, paymentId);
        String base = "/api/admin/payments";
        List<String[]> routes = List.of(
                new String[]{"GET", base + "/financial-cases", null},
                new String[]{"GET", base + "/financial-cases/" + caseId, null},
                new String[]{"POST", base + "/financial-cases/" + caseId + "/acknowledge", "{}"},
                new String[]{"POST", base + "/financial-cases/" + caseId + "/dispositions", "{\"action\":\"RECORD_ACTION\",\"reason\":\"x\"}"},
                new String[]{"GET", base + "/by-reservation/" + reservationId, null},
                new String[]{"GET", base + "/" + paymentId, null},
                new String[]{"GET", base + "/" + paymentId + "/provider-events", null},
                new String[]{"GET", base + "/" + paymentId + "/financial-cases", null});
        for (String[] route : routes) {
            HttpMethod m = HttpMethod.valueOf(route[0]);
            assertThat(call(m, route[1], null, route[2]).getStatusCode().value()).as("%s %s unauthenticated", route[0], route[1]).isEqualTo(401);
            assertThat(call(m, route[1], "local-runtime-buyer", route[2]).getStatusCode().value()).as("%s ordinary buyer", route[1]).isEqualTo(403);
            assertThat(call(m, route[1], "local-runtime-organizer", route[2]).getStatusCode().value()).as("%s organizer without ADMIN", route[1]).isEqualTo(403);
            assertThat(call(m, route[1], "local-runtime-demoted", route[2]).getStatusCode().value()).as("%s token says ADMIN, current authority says USER", route[1]).isEqualTo(403);
        }
        // nothing a refused caller sent had any effect
        assertThat(db.queryForObject("SELECT count(*) FROM payment_dispositions WHERE case_id = ?::uuid AND action IN ('ACKNOWLEDGE','RECORD_ACTION')", Integer.class, caseId)).isZero();

        // the authorised administrator: visibility of the unresolved VNPay payment and its protection
        var byPayment = call(HttpMethod.GET, base + "/" + paymentId, ADMIN_TOKEN, null);
        assertThat(byPayment.getStatusCode().value()).isEqualTo(200);
        assertThat(byPayment.getBody().path("status").asText()).isEqualTo("PENDING");
        assertThat(byPayment.getBody().path("provider").asText()).isEqualTo("VNPAY");
        assertThat(byPayment.getBody().toString()).doesNotContain("LOCAL-TEST-SECRET").doesNotContain("local-runtime-admin").doesNotContain("secureHash");
        var cases = call(HttpMethod.GET, base + "/" + paymentId + "/financial-cases", ADMIN_TOKEN, null);
        assertThat(cases.getBody().toString()).contains("POSSIBLE_CAPTURE_AMBIGUOUS");

        // acknowledge twice = one audit row; a mandatory reason; a real-provider obligation is never closed by a note
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/acknowledge", ADMIN_TOKEN, "{}").getStatusCode().value()).isEqualTo(200);
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/acknowledge", ADMIN_TOKEN, "{}").getStatusCode().value()).isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM payment_dispositions WHERE case_id = ?::uuid AND action = 'ACKNOWLEDGE'", Integer.class, caseId)).isEqualTo(1);
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECORD_ACTION\"}").getStatusCode().value()).isEqualTo(400);
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECORD_ACTION\",\"reason\":\"   \"}").getStatusCode().value()).isEqualTo(400);
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/dispositions", ADMIN_TOKEN, "{\"action\":\"NON_FINANCIAL_CLOSE\",\"reason\":\"close\"}").getStatusCode().value()).isEqualTo(409);
        assertThat(call(HttpMethod.POST, base + "/financial-cases/" + caseId + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECORD_ACTION\",\"reason\":\"Contacted the provider\"}").getStatusCode().value()).isEqualTo(200);

        // audit history: append-only, attributed to the real administrator, starting with the system's own opening record
        var actions = db.queryForList("SELECT action, actor, actor_role FROM payment_dispositions WHERE case_id = ?::uuid ORDER BY disposition_id", caseId);
        assertThat(actions).extracting(r -> r.get("action")).containsExactly("SYSTEM_OPENED", "ACKNOWLEDGE", "RECORD_ACTION");
        assertThat(actions.get(1).get("actor")).isEqualTo(ADMIN);
        assertThat(actions.get(2).get("actor")).isEqualTo(ADMIN);

        // no fabricated monetary refund: nothing in the payment, the refund fields or the ticket moved
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(refundState(order)).isEqualTo("NONE");
        assertThat(db.queryForObject("SELECT count(*) FROM payment_requests WHERE txn_ref = ? AND (refunded_at IS NOT NULL OR refund_request_id IS NOT NULL)", Integer.class, order.ref())).isZero();
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();

        // an unauthorised ticket-status mutation is refused too: a buyer is 403, a foreign organizer 404, and REFUNDED can never be set by hand
        String statusPath = "/api/ticket/" + order.ticketId() + "/status";
        assertThat(call(HttpMethod.PATCH, statusPath, "local-runtime-buyer", "{\"status\":\"VOID\",\"reason\":\"x\"}").getStatusCode().value()).isEqualTo(403);
        assertThat(call(HttpMethod.PATCH, statusPath, "local-runtime-organizer", "{\"status\":\"VOID\",\"reason\":\"x\"}").getStatusCode().value()).isEqualTo(404);
        assertThat(call(HttpMethod.PATCH, statusPath, ADMIN_TOKEN, "{\"status\":\"REFUNDED\",\"reason\":\"manual\"}").getStatusCode().value()).isIn(400, 409);
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.RESERVED);
    }

    @Test
    void anActiveRefundClaimBlocksTransferAndScanAndHoldsNoLockDuringTheProviderCall() throws Exception {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        LOSE_FIRST_REFUND_ACK.put(order.ref(), true); // the provider call stays in flight for ~15 s
        String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
        try (var executor = Executors.newSingleThreadExecutor()) {
            var inFlight = executor.submit(() -> post(path, ADMIN_TOKEN).getStatusCode().value());
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(
                    db.queryForObject("SELECT refund_state FROM payment_requests WHERE txn_ref = ?", String.class, order.ref())).isEqualTo("SUBMITTING"));

            // transfer is refused while the claim is active
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> transfers.transferTicket(
                    new com.ticketing.catalog.application.port.TransferTicketCommand(order.ticketId(), order.buyer(), "friend@example.test", "Friend")))
                    .hasMessageContaining("refund is in progress");
            // the gate refuses the scan
            assertThat(checkin(order)).isEqualTo("TICKET_VOIDED");
            assertThat(db.queryForObject("SELECT reason FROM voided_tickets WHERE ticket_id = ?", String.class, order.ticketId())).isEqualTo("refund pending");
            // no row or advisory lock is held by the refund thread while it waits for the provider: a competing lock-taking statement does not block
            Boolean locked = db.queryForObject("SELECT (SELECT count(*) FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid "
                    + "WHERE a.state = 'idle in transaction' AND a.query LIKE '%payment_requests%') = 0", Boolean.class);
            assertThat(locked).isTrue();
            db.queryForObject("SELECT ticket_id FROM tickets WHERE ticket_id = ? FOR UPDATE NOWAIT", UUID.class, order.ticketId());

            assertThat(inFlight.get(40, TimeUnit.SECONDS)).isEqualTo(409); // unconfirmed after the provider timeout
        }
        assertThat(db.queryForObject("SELECT refund_state FROM payment_requests WHERE txn_ref = ?", String.class, order.ref())).isEqualTo("UNCONFIRMED");
        assertThat(openCases(order, "REFUND_UNCONFIRMED")).isEqualTo(1);
        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
    }


    private ResponseEntity<JsonNode> call(HttpMethod method, String path, String bearer, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (bearer != null) {
            headers.setBearerAuth(bearer);
        }
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    /** D-13: admin list/filters, case queue, acknowledge, dispositions and provider events; buyers are refused; no secrets exposed. */
    @Test
    void adminFinancialApisFilterAcknowledgeAndRecordDispositionsWithoutClosingARealObligation() {
        Order order = newOrder();
        assertThat(sendIpnRaw(order, "00", "07")).isEqualTo("99"); // possible capture: not final, provider is asked to retry
        assertThat(openCases(order, "POSSIBLE_CAPTURE_AMBIGUOUS")).isEqualTo(1);
        String paymentId = order.payment().getPaymentRequestId().toString();

        assertThat(call(HttpMethod.GET, "/api/admin/payments", "local-runtime-buyer", null).getStatusCode().value()).isEqualTo(403);
        assertThat(call(HttpMethod.GET, "/api/admin/payments", null, null).getStatusCode().value()).isEqualTo(401);

        var list = call(HttpMethod.GET, "/api/admin/payments?provider=VNPAY&status=PENDING&q=" + order.ref() + "&size=500", ADMIN_TOKEN, null);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        assertThat(list.getBody().path("total").asLong()).isEqualTo(1);
        assertThat(list.getBody().path("size").asInt()).isEqualTo(100); // page size is capped
        var item = list.getBody().path("items").get(0);
        assertThat(item.path("paymentRequestId").asText()).isEqualTo(paymentId);
        assertThat(item.path("providerEnvironment").asText()).isEqualTo("VNPAY_SANDBOX");
        assertThat(item.toString()).doesNotContain("LOCAL-TEST-SECRET").doesNotContain("secureHash").doesNotContain("paymentUrl");
        assertThat(call(HttpMethod.GET, "/api/admin/payments?provider=MOCK&q=" + order.ref(), ADMIN_TOKEN, null)
                .getBody().path("total").asLong()).isZero();

        var events = call(HttpMethod.GET, "/api/admin/payments/" + paymentId + "/provider-events", ADMIN_TOKEN, null);
        assertThat(events.getStatusCode().value()).isEqualTo(200);
        assertThat(events.getBody().size()).isGreaterThanOrEqualTo(1);
        assertThat(events.getBody().toString()).doesNotContain("LOCAL-TEST-SECRET").doesNotContain("vnp_SecureHash");
        assertThat(call(HttpMethod.GET, "/api/admin/payments/" + UUID.randomUUID() + "/provider-events", ADMIN_TOKEN, null)
                .getStatusCode().value()).isEqualTo(404);

        var cases = call(HttpMethod.GET, "/api/admin/payments/financial-cases?type=POSSIBLE_CAPTURE_AMBIGUOUS&state=OPEN", ADMIN_TOKEN, null);
        assertThat(cases.getStatusCode().value()).isEqualTo(200);
        String caseId = null;
        for (var c : cases.getBody().path("items")) {
            if (c.path("paymentRequestId").asText().equals(paymentId)) {
                caseId = c.path("caseId").asText();
            }
        }
        assertThat(caseId).isNotNull();
        String base = "/api/admin/payments/financial-cases/" + caseId;

        assertThat(call(HttpMethod.POST, base + "/acknowledge", ADMIN_TOKEN, "{}").getStatusCode().value()).isEqualTo(200);
        assertThat(call(HttpMethod.POST, base + "/acknowledge", ADMIN_TOKEN, "{}").getStatusCode().value()).isEqualTo(200); // idempotent
        assertThat(db.queryForObject("SELECT count(*) FROM payment_dispositions WHERE case_id = ?::uuid AND action = 'ACKNOWLEDGE'",
                Integer.class, caseId)).isLessThanOrEqualTo(1);

        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN, "{\"action\":\"BOGUS\",\"reason\":\"x\"}")
                .getStatusCode().value()).isEqualTo(400);
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECORD_ACTION\",\"reason\":\" \"}")
                .getStatusCode().value()).isEqualTo(400);
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECORD_ACTION\",\"reason\":\"Contacted provider\"}")
                .getStatusCode().value()).isEqualTo(200);
        // a real-provider obligation is never closed by a note, and an external refund needs evidence and never writes REFUNDED
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN, "{\"action\":\"NON_FINANCIAL_CLOSE\",\"reason\":\"close\"}")
                .getStatusCode().value()).isEqualTo(409);
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN,
                "{\"action\":\"EXTERNAL_REFUND_RECORDED\",\"reason\":\"manual\"}").getStatusCode().value()).isEqualTo(400);
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN,
                "{\"action\":\"EXTERNAL_REFUND_RECORDED\",\"reason\":\"manual\",\"evidenceType\":\"BANK_REF\",\"evidenceReference\":\"R-1\"}")
                .getStatusCode().value()).isEqualTo(200);
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(db.queryForObject("SELECT state FROM payment_financial_cases WHERE case_id = ?::uuid", String.class, caseId))
                .isNotEqualTo("CLOSED");

        var detail = call(HttpMethod.GET, base, ADMIN_TOKEN, null);
        assertThat(detail.getStatusCode().value()).isEqualTo(200);
        assertThat(detail.getBody().path("dispositions").size()).isGreaterThanOrEqualTo(3);

        // recheck brings the payment forward on the reconciliation schedule
        db.update("UPDATE payment_requests SET next_query_at = now() + interval '1 hour' WHERE txn_ref = ?", order.ref());
        assertThat(call(HttpMethod.POST, base + "/dispositions", ADMIN_TOKEN, "{\"action\":\"RECHECK_PROVIDER\",\"reason\":\"recheck\"}")
                .getStatusCode().value()).isEqualTo(200);
        assertThat(db.queryForObject("SELECT next_query_at <= now() FROM payment_requests WHERE txn_ref = ?", Boolean.class, order.ref())).isTrue();
    }


    /** D-10 / SUP-RS-06: cancelling an event opens exactly one durable obligation case per captured payment with ISSUED tickets. */
    @Test
    void cancellingAnEventOpensOneObligationCaseForEachCapturedPaymentWithIssuedTickets() {
        Order captured = newOrder();
        sendSuccessfulIpn(captured);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(captured)).isEqualTo(TicketStatus.ISSUED));
        Order pending = newOrder(); // different event: untouched
        UUID eventId = tickets.getTicket(captured.ticketId()).getEventId();

        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));
        assertThat(openCases(captured, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isEqualTo(1);
        assertThat(openCases(pending, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isZero();
        assertThat(paymentStatus(captured)).isEqualTo("COMPLETED"); // the case records the obligation; money moves only via a confirmed refund
        // re-running the hook is idempotent
        db.update("UPDATE payment_requests SET status = status WHERE txn_ref = ?", captured.ref());
        assertThat(openCases(captured, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isEqualTo(1);
    }


    /** SUP-RF-09: a scan and a refund of the same ticket race on real PostgreSQL; exactly one side wins and the money never moves for a used ticket. */
    @Test
    void aRefundRacingAScanNeverRefundsAnAdmittedTicketNorAdmitsARefundedOne() throws Exception {
        for (int round = 0; round < 4; round++) {
            Order order = newOrder();
            sendSuccessfulIpn(order);
            await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
            String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
            var start = new java.util.concurrent.CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var scan = pool.submit(() -> { start.await(); return checkin(order); });
                var refund = pool.submit(() -> { start.await(); return post(path, ADMIN_TOKEN).getStatusCode().value(); });
                start.countDown();
                String scanOutcome = scan.get(60, TimeUnit.SECONDS);
                int refundStatus = refund.get(60, TimeUnit.SECONDS);
                boolean admitted = "ACCEPTED".equals(scanOutcome);
                String status = paymentStatus(order);
                assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isLessThanOrEqualTo(1);
                if (admitted) {
                    assertThat(refundStatus).as("round %d: an admitted ticket cannot be refunded", round).isEqualTo(409);
                    assertThat(status).isEqualTo("COMPLETED");
                    assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
                } else {
                    assertThat(scanOutcome).as("round %d", round).isEqualTo("TICKET_VOIDED");
                    assertThat(refundStatus).isEqualTo(200);
                    assertThat(status).isEqualTo("REFUNDED");
                }
            }
        }
    }

    /** SUP-RS-06: a refund racing the event cancellation completes without deadlock and leaves no stale obligation behind. */
    @Test
    void aRefundRacingTheEventCancellationLeavesAConsistentLedger() throws Exception {
        for (int round = 0; round < 3; round++) {
            Order order = newOrder();
            sendSuccessfulIpn(order);
            await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
            UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
            String path = "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
            var start = new java.util.concurrent.CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var cancel = pool.submit(() -> {
                    start.await();
                    updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null, null, null,
                            com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Venue closed", ADMIN));
                    return true;
                });
                var refund = pool.submit(() -> { start.await(); return post(path, ADMIN_TOKEN).getStatusCode().value(); });
                start.countDown();
                assertThat(cancel.get(60, TimeUnit.SECONDS)).isTrue();
                int refundStatus = refund.get(60, TimeUnit.SECONDS);
                assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isLessThanOrEqualTo(1);
                String status = paymentStatus(order);
                if ("REFUNDED".equals(status)) {
                    assertThat(refundStatus).isEqualTo(200);
                    assertThat(ticketStatus(order)).isNotEqualTo(TicketStatus.ISSUED);
                    assertThat(openCases(order, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).as("round %d: refunded obligation is closed", round).isZero();
                } else {
                    assertThat(status).isEqualTo("COMPLETED");
                    assertThat(openCases(order, "CAPTURE_ON_CANCELLED_EVENT_ISSUED")).isLessThanOrEqualTo(1);
                }
            }
        }
    }


    // ------------------------------------------------------------------ BATCH-05 checkpoint-2 evidence

    /** Brings a captured VNPAY order to COMPLETED with an ISSUED ticket. */
    private Order issuedOrder() {
        Order order = newOrder();
        sendSuccessfulIpn(order);
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
        return order;
    }

    private String refundPath(Order order) {
        return "/api/payment/requests/" + order.payment().getPaymentRequestId() + "/refund";
    }

    private String refundState(Order order) {
        return db.queryForObject("SELECT refund_state FROM payment_requests WHERE txn_ref = ?", String.class, order.ref());
    }

    /**
     * SUP-RF-18 (Technical Lead decision: no idle-time criterion). While an ACTIVE device designated for the event exists and the ticket's
     * validity window is open, offline admissions may still be queued, so a voluntary refund is refused whatever the device's last contact.
     */
    @Test
    void aVoluntaryRefundIsRefusedWhileADesignatedOfflineDeviceCouldStillHoldQueuedScans() {
        Order order = issuedOrder();
        UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
        UUID typeId = ticketTypeOf(order);
        var original = db.queryForMap("SELECT valid_from, valid_until FROM ticket_types WHERE ticket_type_id = ?", typeId);
        UUID deviceId = null;
        try {
            db.update("UPDATE ticket_types SET valid_from = now() - interval '1 hour', valid_until = now() + interval '30 days' WHERE ticket_type_id = ?", typeId);
            deviceId = devices.registerDevice(new RegisterDeviceCommand("Offline gate", eventId, ADMIN)).device().getDeviceId();
            // a device that has just synced is still a possible holder of queued scans: recency is not evidence
            db.update("UPDATE checkin_devices SET last_seen_at = now() WHERE device_id = ?", deviceId);

            assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
            assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
            assertThat(refundState(order)).isEqualTo("NONE");
            assertThat(cacheVoided(order)).as("no hold is left behind by a refused refund").isFalse();
            assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
            assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("repeated ADMIN request stays refused").isEqualTo(409);
            assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();

            // D-15: revocation does not prove that previously accepted offline scans were synchronized, so the refund stays refused
            db.update("UPDATE checkin_devices SET status = 'REVOKED', revoked_at = now() WHERE device_id = ?", deviceId);
            assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("a revoked designated device is not proof of sync").isEqualTo(409);
            // neither does the end of the validity window
            db.update("UPDATE ticket_types SET valid_from = now() - interval '3 days', valid_until = now() - interval '1 day' WHERE ticket_type_id = ?", typeId);
            assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).as("an ended window is not proof of sync").isEqualTo(409);
            assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
            assertThat(refundState(order)).isEqualTo("NONE");
            assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        } finally {
            if (deviceId != null) {
                db.update("DELETE FROM checkin_devices WHERE device_id = ?", deviceId); // the guard counts revoked devices too; keep the shared event clean
            }
            db.update("UPDATE ticket_types SET valid_from = ?, valid_until = ? WHERE ticket_type_id = ?", original.get("valid_from"), original.get("valid_until"), typeId);
        }
    }

    /** A global (not event-scoped) device is not a designated offline admission authority (BRule-012), so it does not block a voluntary refund. */
    @Test
    void aGlobalDeviceIsNotAnOfflineAdmissionAuthorityAndDoesNotBlockAVoluntaryRefund() {
        Order order = issuedOrder();
        UUID typeId = ticketTypeOf(order);
        var original = db.queryForMap("SELECT valid_from, valid_until FROM ticket_types WHERE ticket_type_id = ?", typeId);
        UUID globalDevice = null;
        try {
            db.update("UPDATE ticket_types SET valid_from = now() - interval '1 hour', valid_until = now() + interval '30 days' WHERE ticket_type_id = ?", typeId);
            globalDevice = devices.registerDevice(new RegisterDeviceCommand("Global gate", null, ADMIN)).device().getDeviceId();
            assertThat(post(refundPath(order), ADMIN_TOKEN).getStatusCode().value()).isEqualTo(200);
        } finally {
            if (globalDevice != null) {
                db.update("DELETE FROM checkin_devices WHERE device_id = ?", globalDevice);
            }
            db.update("UPDATE ticket_types SET valid_from = ?, valid_until = ? WHERE ticket_type_id = ?", original.get("valid_from"), original.get("valid_until"), typeId);
        }
    }

    private UUID ticketTypeOf(Order order) {
        return db.queryForObject("SELECT ticket_type_id FROM tickets WHERE ticket_id = ?", UUID.class, order.ticketId());
    }

    /** Test helper: the durable state a JVM would leave behind when it dies after the claim commit. */
    private UUID simulateCommittedClaim(Order order, String state, boolean heldTickets) {
        UUID requestId = UUID.randomUUID();
        db.update("UPDATE payment_requests SET refund_request_id = ?, refund_state = ?, refund_kind = 'VOLUNTARY', refund_reason = 'crash window test', "
                + "refund_requested_by = ?, refund_requested_at = now() - interval '5 minutes', "
                + "refund_submit_started_at = CASE WHEN ? = 'SUBMITTING' THEN now() - interval '5 minutes' END WHERE txn_ref = ?",
                requestId, state, ADMIN, state, order.ref());
        if (heldTickets) {
            db.update("INSERT INTO voided_tickets(ticket_id, reason, voided_at) VALUES (?, 'refund pending', now()) ON CONFLICT DO NOTHING", order.ticketId());
        }
        return requestId;
    }

    /** SUP-RF-15 window 1: died after the claim committed, before SUBMITTING. The recovery sends the provider command exactly once. */
    @Test
    void aClaimThatCrashedBeforeSubmittingIsSentExactlyOnceByRecovery() {
        Order order = issuedOrder();
        UUID requestId = simulateCommittedClaim(order, "CLAIMED", true);
        refundService.reconcile();
        refundService.reconcile(); // a second pass must not send another command
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isEqualTo(1);
        assertThat(REFUND_REQUEST_IDS.get(order.ref())).isNotBlank();
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(db.queryForObject("SELECT refund_request_id FROM payment_requests WHERE txn_ref = ?", UUID.class, order.ref())).isEqualTo(requestId);
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
        assertThat(db.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'payment-refunded' AND aggregate_id = ?",
                Integer.class, order.payment().getPaymentRequestId().toString())).isEqualTo(1);
    }

    /** SUP-RF-15 window 2: died after SUBMITTING and the provider did receive the command: lookup confirms it, nothing is re-sent. */
    @Test
    void aSubmissionThatCrashedAfterTheProviderReceivedItIsConfirmedByLookupWithoutResending() {
        Order order = issuedOrder();
        simulateCommittedClaim(order, "SUBMITTING", true);
        SHOW_REFUND_IN_QUERY.put(order.ref(), true);
        refundService.reconcile();
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).as("lookup only: no refund command").isZero();
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(refundState(order)).isEqualTo("CONFIRMED");
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.REFUNDED);
    }

    /** SUP-RF-15 window 3: died after SUBMITTING and the provider has no trace: stays unconfirmed, never blindly re-sent, ticket stays held. */
    @Test
    void anAmbiguousSubmissionIsNeverBlindlyResentAndKeepsTheHold() {
        Order order = issuedOrder();
        simulateCommittedClaim(order, "SUBMITTING", true);
        refundService.reconcile();
        refundService.reconcile();
        assertThat(REFUND_CALLS.getOrDefault(order.ref(), 0)).isZero();
        assertThat(paymentStatus(order)).isEqualTo("COMPLETED");
        assertThat(refundState(order)).isEqualTo("UNCONFIRMED");
        assertThat(openCases(order, "REFUND_UNCONFIRMED")).isEqualTo(1);
        assertThat(cacheVoided(order)).isTrue();
        assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED);
    }

    /** SUP-RS-07: the (slow) refund response and the reconciliation lookup both try to settle the same refund; exactly one outcome is applied. */
    @Test
    void aRefundResponseRacingTheReconciliationLookupAppliesExactlyOneOutcome() throws Exception {
        Order order = issuedOrder();
        LOSE_FIRST_REFUND_ACK.put(order.ref(), true); // the provider processes the command but its answer is held back ~17 s
        SHOW_REFUND_IN_QUERY.put(order.ref(), true);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var inFlight = executor.submit(() -> post(refundPath(order), ADMIN_TOKEN).getStatusCode().value());
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(refundState(order)).isEqualTo("SUBMITTING"));
            db.update("UPDATE payment_requests SET refund_requested_at = now() - interval '5 minutes' WHERE txn_ref = ?", order.ref());
            refundService.reconcile(); // lookup confirms the refund while the original call is still waiting
            assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
            inFlight.get(40, TimeUnit.SECONDS); // the late/lost response must not change anything
        }
        assertThat(paymentStatus(order)).isEqualTo("REFUNDED");
        assertThat(refundState(order)).isEqualTo("CONFIRMED");
        assertThat(REFUND_CALLS.get(order.ref())).isEqualTo(1);
        assertThat(openCases(order, "REFUND_UNCONFIRMED")).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'payment-refunded' AND aggregate_id = ?",
                Integer.class, order.payment().getPaymentRequestId().toString())).isEqualTo(1);
    }

    /** SUP-FC-09: FREE orders and tickets issued without a payment never create a commercial refund obligation or provider command. */
    @Test
    void freeOrdersAndPaymentlessTicketsNeverProduceARefundObligation() {
        var event = events.createEvent(new CreateEventCommand("Free fixture " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        var type = types.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "Free", 0, 10,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(32))));
        String buyer = "free-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        var reservation = reserve.reserveTickets(new ReserveTicketCommand(buyer, type.getTicketTypeId(), 1, "Fixture", buyer));
        var payment = createPayment.createPaymentRequest(new CreatePaymentRequestCommand(buyer, reservation.reservationId(), null, "127.0.0.1"));
        assertThat(payment.getProvider()).isEqualTo("FREE");
        UUID ticketId = reservation.tickets().getFirst().getTicketId();
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(tickets.getTicket(ticketId).getStatus()).isEqualTo(TicketStatus.ISSUED));

        assertThat(post("/api/payment/requests/" + payment.getPaymentRequestId() + "/refund", ADMIN_TOKEN).getStatusCode().value()).isEqualTo(409);
        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(event.getEventId(), null, null, null, null, null, null,
                com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Cancelled", ADMIN));
        assertThat(db.queryForObject("SELECT count(*) FROM payment_financial_cases WHERE payment_request_id = ?", Integer.class, payment.getPaymentRequestId()))
                .isZero();
        assertThat(db.queryForObject("SELECT refund_state FROM payment_requests WHERE payment_request_id = ?", String.class, payment.getPaymentRequestId()))
                .isEqualTo("NONE");
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE payment_request_id = ?", String.class, payment.getPaymentRequestId()))
                .isEqualTo("COMPLETED");
    }

    /**
     * SUP-LK-01: observed lock behaviour under a mixed workload on the same payments (IPN settle, ambiguous IPN, sync, reconcile, admin case
     * actions, refund, scan, transfer, event cancellation). Evidence is the PostgreSQL deadlock counter (pg_stat_database.deadlocks) plus a
     * sampler of blocked sessions; it shows no deadlock occurred in these rounds. It does NOT prove deadlock freedom in general.
     */
    @Test
    void mixedConcurrentWorkloadProducesNoDeadlockAndTheSamplerObservesBlockedSessionsOnly() throws Exception {
        long deadlocksBefore = db.queryForObject("SELECT deadlocks FROM pg_stat_database WHERE datname = current_database()", Long.class);
        var maxBlocked = new java.util.concurrent.atomic.AtomicInteger();
        var samples = new java.util.concurrent.atomic.AtomicInteger();
        var lockTypes = java.util.concurrent.ConcurrentHashMap.<String>newKeySet();
        var running = new java.util.concurrent.atomic.AtomicBoolean(true);
        var failures = new java.util.concurrent.ConcurrentLinkedQueue<Throwable>();
        Thread sampler = Thread.ofPlatform().daemon().start(() -> {
            while (running.get()) {
                try {
                    int blocked = db.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE cardinality(pg_blocking_pids(pid)) > 0", Integer.class);
                    maxBlocked.accumulateAndGet(blocked, Math::max);
                    lockTypes.addAll(db.queryForList("SELECT DISTINCT locktype FROM pg_locks WHERE NOT granted", String.class));
                    samples.incrementAndGet();
                    Thread.sleep(15);
                } catch (InterruptedException e) {
                    return;
                } catch (RuntimeException ignored) {
                    // sampling must never disturb the workload
                }
            }
        });
        try {
            for (int round = 0; round < 3; round++) {
                Order order = newOrder();
                String ref = order.ref();
                try (var pool = Executors.newFixedThreadPool(6)) {
                    var start = new java.util.concurrent.CountDownLatch(1);
                    List<java.util.concurrent.Future<?>> work = new java.util.ArrayList<>();
                    java.util.function.Consumer<Runnable> go = r -> work.add(pool.submit(() -> {
                        try {
                            start.await();
                            r.run();
                        } catch (Throwable t) {
                            failures.add(t);
                        }
                    }));
                    go.accept(() -> sendIpnRaw(order, "00", "07"));
                    go.accept(() -> sendIpnRaw(order, "00", "00"));
                    go.accept(() -> onlinePayment.sync(ref, order.buyer()));
                    go.accept(() -> { makeDue(order); onlinePayment.reconcile(); });
                    go.accept(() -> call(HttpMethod.GET, "/api/admin/payments?q=" + ref, ADMIN_TOKEN, null));
                    go.accept(() -> { makeDue(order); onlinePayment.reconcile(); });
                    start.countDown();
                    for (var f : work) {
                        f.get(90, TimeUnit.SECONDS);
                    }
                }
                await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(paymentStatus(order)).isEqualTo("COMPLETED"));
                await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(ticketStatus(order)).isEqualTo(TicketStatus.ISSUED));
                UUID eventId = tickets.getTicket(order.ticketId()).getEventId();
                try (var pool = Executors.newFixedThreadPool(5)) {
                    var start = new java.util.concurrent.CountDownLatch(1);
                    List<java.util.concurrent.Future<?>> work = new java.util.ArrayList<>();
                    java.util.function.Consumer<Runnable> go = r -> work.add(pool.submit(() -> {
                        try {
                            start.await();
                            r.run();
                        } catch (Throwable t) {
                            failures.add(t);
                        }
                    }));
                    go.accept(() -> post(refundPath(order), ADMIN_TOKEN));
                    go.accept(() -> checkin(order));
                    go.accept(() -> { try { transfers.transferTicket(new com.ticketing.catalog.application.port.TransferTicketCommand(
                            order.ticketId(), order.buyer(), "friend@example.test", "Friend")); } catch (RuntimeException expected) { /* refused when refund wins */ } });
                    go.accept(() -> updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, null, null, null, null,
                            null, null, com.ticketing.catalog.domain.model.EventStatus.CANCELLED, null, null, null, false, "Cancelled", ADMIN)));
                    go.accept(() -> { makeDue(order); refundService.reconcile(); });
                    start.countDown();
                    for (var f : work) {
                        f.get(90, TimeUnit.SECONDS);
                    }
                }
            }
        } finally {
            running.set(false);
            sampler.interrupt();
        }
        long deadlocksAfter = db.queryForObject("SELECT deadlocks FROM pg_stat_database WHERE datname = current_database()", Long.class);
        System.out.println("SUP-LK-01 observation: rounds=3 samples=" + samples.get() + " maxBlockedSessions=" + maxBlocked.get()
                + " waitingLockTypes=" + lockTypes + " deadlocksDelta=" + (deadlocksAfter - deadlocksBefore) + " threadFailures=" + failures.size());
        assertThat(deadlocksAfter - deadlocksBefore).as("PostgreSQL deadlock counter").isZero();
        assertThat(failures.stream().filter(t -> String.valueOf(t.getMessage()).toLowerCase().contains("deadlock")).toList()).isEmpty();
    }

    record Order(PaymentRequest payment, UUID ticketId, String buyer) {
        String ref() { return payment.getTxnRef(); }
    }
}
