package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * D-11 provider registry on real PostgreSQL: MOCK and the VNPay Simulator configuration coexist, MOCK is hidden from ordinary buyers
 * and refused on a direct API call, an authorized test account can still use it, FREE is never client selected, and a replay naming
 * another method never converts an existing payment. No call leaves the JVM (VNPay initiation only builds a signed redirect URL).
 */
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
        "ticketing.require-verified-email=false",
        // no legacy provider property: the explicit capabilities decide
        "ticketing.payment.vnpay.enabled=true",
        "ticketing.payment.vnpay.initiation-enabled=true",
        "ticketing.payment.vnpay.recovery-enabled=false",
        "ticketing.payment.vnpay.tmn-code=TMN",
        "ticketing.payment.vnpay.hash-secret=LOCAL-TEST-SECRET",
        "ticketing.payment.vnpay.return-url=http://localhost/return",
        "ticketing.payment.mock.enabled=true",
        "ticketing.payment.mock.customer-checkout-enabled=false",
        "ticketing.payment.mock.authorized-accounts=qa-tester@example.test",
        "ticketing.payment.allow-force-outcome=true",
        "ticketing.payment.reconcile.interval-ms=3600000"
})
class PaymentProviderRegistryIT {
    private static final String BUYER = "ordinary-buyer@example.test";
    private static final String TESTER = "qa-tester@example.test";
    private static final String ADMIN = "registry-admin@example.test";

    @Autowired CreateEventUseCase events;
    @Autowired CreateTicketTypeUseCase types;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired JdbcTemplate db;
    @Autowired TestRestTemplate http;
    @MockBean JwtDecoder jwtDecoder;
    @MockBean com.ticketing.shared.security.CurrentAuthorityClient authorityClient;
    @MockBean JavaMailSender mail;

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode("t-buyer")).thenReturn(token("t-buyer", BUYER, "USER"));
        when(jwtDecoder.decode("t-tester")).thenReturn(token("t-tester", TESTER, "USER"));
        when(jwtDecoder.decode("t-admin")).thenReturn(token("t-admin", ADMIN, "ADMIN"));
        when(authorityClient.resolve(org.mockito.ArgumentMatchers.any(Jwt.class))).thenAnswer(inv -> {
            Jwt jwt = inv.getArgument(0);
            return new com.ticketing.shared.security.CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    private static Jwt token(String value, String email, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(email).claim("email", email).claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }

    private UUID reservationFor(String email, long price) {
        var event = events.createEvent(new CreateEventCommand("Registry " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31))));
        var type = types.createTicketType(new CreateTicketTypeCommand(event.getEventId(), "GA", price, 10,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(32))));
        return reserve.reserveTickets(new ReserveTicketCommand(email, type.getTicketTypeId(), 1, "Holder", email)).reservationId();
    }

    private ResponseEntity<JsonNode> call(HttpMethod method, String path, String bearer, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearer);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> pay(String bearer, UUID reservation, String extra) {
        return call(HttpMethod.POST, "/api/payment/requests", bearer, "{\"reservationId\":\"" + reservation + "\"" + extra + "}");
    }

    private int paymentRows(UUID reservation) {
        return db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id = ?", Integer.class, reservation);
    }

    /** G5-A control: with `ticketing.payment.vnpay.refund-enabled` unset (default false) no provider refund command can be submitted. */
    @Test
    void refundSubmissionIsDisabledByDefaultEvenForAdmins() {
        var response = call(HttpMethod.POST, "/api/payment/requests/" + UUID.randomUUID() + "/refund", "t-admin", "{\"reason\":\"G5-A guard\"}");
        org.assertj.core.api.Assertions.assertThat(response.getStatusCode().value()).isEqualTo(409);
        org.assertj.core.api.Assertions.assertThat(response.getBody().path("message").asText()).containsIgnoringCase("disabled");
    }

    @Test
    void capabilitiesListOnlyWhatTheCallerCanActuallyStart() {
        var buyer = call(HttpMethod.GET, "/api/payment/capabilities", "t-buyer", null).getBody();
        assertThat(buyer.path("methods")).hasSize(1);
        assertThat(buyer.path("methods").get(0).path("code").asText()).isEqualTo("VNPAY");
        assertThat(buyer.path("methods").get(0).path("environment").asText()).isEqualTo("VNPAY_SANDBOX");
        var tester = call(HttpMethod.GET, "/api/payment/capabilities", "t-tester", null).getBody();
        assertThat(tester.path("methods")).hasSize(2);
        assertThat(tester.path("methods").get(0).path("code").asText()).isEqualTo("VNPAY");
        assertThat(tester.path("methods").get(1).path("code").asText()).isEqualTo("MOCK");
        assertThat(tester.path("methods").get(1).path("purpose").asText()).isEqualTo("TEST");
        // ADMIN gets no implicit MOCK capability
        assertThat(call(HttpMethod.GET, "/api/payment/capabilities", "t-admin", null).getBody().path("methods")).hasSize(1);
    }

    @Test
    void anOrdinaryBuyerCannotReachMockByAnyDirectCallAndDefaultsToVnpay() {
        UUID reservation = reservationFor(BUYER, 5_000_000);
        assertThat(pay("t-buyer", reservation, ",\"method\":\"MOCK\"").getStatusCode().value()).isEqualTo(403);
        assertThat(pay("t-buyer", reservation, ",\"forceOutcome\":\"COMPLETED\"").getStatusCode().is4xxClientError()).isTrue();
        assertThat(paymentRows(reservation)).isZero();

        var created = pay("t-buyer", reservation, "");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getBody().path("method").asText()).isEqualTo("VNPAY");
        assertThat(created.getBody().path("status").asText()).isEqualTo("PENDING");
        assertThat(created.getBody().path("paymentUrl").asText()).startsWith("https://");
        assertThat(db.queryForObject("SELECT provider_environment FROM payment_requests WHERE reservation_id = ?", String.class, reservation))
                .isEqualTo("VNPAY_SANDBOX");
    }

    @Test
    void anAuthorizedTestAccountCanUseMockAndAnAdminDoesNotBypassOwnership() {
        UUID reservation = reservationFor(TESTER, 5_000_000);
        // ADMIN is not the owner: same 404 as anyone else, no payment
        assertThat(pay("t-admin", reservation, ",\"method\":\"MOCK\"").getStatusCode().value()).isEqualTo(404);
        assertThat(paymentRows(reservation)).isZero();

        var created = pay("t-tester", reservation, ",\"method\":\"MOCK\",\"forceOutcome\":\"COMPLETED\"");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getBody().path("method").asText()).isEqualTo("MOCK");
        assertThat(created.getBody().path("status").asText()).isEqualTo("COMPLETED");
        assertThat(db.queryForObject("SELECT provider_environment FROM payment_requests WHERE reservation_id = ?", String.class, reservation))
                .isEqualTo("MOCK_SIMULATED");
        // historical MOCK lookup stays available to the owner and only to the owner
        assertThat(call(HttpMethod.GET, "/api/payment/requests/by-reservation/" + reservation, "t-tester", null).getStatusCode().value()).isEqualTo(200);
        assertThat(call(HttpMethod.GET, "/api/payment/requests/by-reservation/" + reservation, "t-buyer", null).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void forceOutcomeIsRefusedForVnpayEvenForAnAuthorizedAccount() {
        UUID reservation = reservationFor(TESTER, 5_000_000);
        assertThat(pay("t-tester", reservation, ",\"method\":\"VNPAY\",\"forceOutcome\":\"COMPLETED\"").getStatusCode().is4xxClientError()).isTrue();
        assertThat(paymentRows(reservation)).isZero();
    }

    @Test
    void aClientCanNeverSelectFreeAndAnUnknownMethodIsRejectedBeforeAnyWork() {
        UUID reservation = reservationFor(BUYER, 5_000_000);
        assertThat(pay("t-buyer", reservation, ",\"method\":\"FREE\"").getStatusCode().value()).isEqualTo(400);
        assertThat(pay("t-buyer", reservation, ",\"method\":\"PAYPAL\"").getStatusCode().value()).isEqualTo(400);
        assertThat(paymentRows(reservation)).isZero();
    }

    @Test
    void aReplayNamingAnotherMethodNeverConvertsTheExistingPayment() {
        UUID reservation = reservationFor(BUYER, 5_000_000);
        var first = pay("t-buyer", reservation, ",\"method\":\"VNPAY\"");
        assertThat(first.getStatusCode().value()).isEqualTo(201);
        String id = first.getBody().path("paymentRequestId").asText();

        var same = pay("t-buyer", reservation, ",\"method\":\"VNPAY\"");
        assertThat(same.getStatusCode().value()).isEqualTo(201);
        assertThat(same.getBody().path("paymentRequestId").asText()).isEqualTo(id);
        var omitted = pay("t-buyer", reservation, "");
        assertThat(omitted.getBody().path("paymentRequestId").asText()).isEqualTo(id);

        assertThat(pay("t-buyer", reservation, ",\"method\":\"MOCK\"").getStatusCode().value()).isEqualTo(409);
        assertThat(paymentRows(reservation)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT provider FROM payment_requests WHERE reservation_id = ?", String.class, reservation)).isEqualTo("VNPAY");
    }

    @Test
    void aZeroTotalIsAutomaticallyFreeWithNoProviderAndNoMethodNeeded() {
        UUID reservation = reservationFor(BUYER, 0);
        var created = pay("t-buyer", reservation, "");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getBody().path("method").asText()).isEqualTo("FREE");
        assertThat(created.getBody().path("status").asText()).isEqualTo("COMPLETED");
        assertThat(db.queryForObject("SELECT provider_environment FROM payment_requests WHERE reservation_id = ?", String.class, reservation))
                .isEqualTo("FREE");
    }
}
