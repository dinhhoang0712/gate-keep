package com.ticketing;

import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.ManageCouponsUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.model.CouponType;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.checkin.application.port.RevokeDeviceCommand;
import com.ticketing.checkin.application.port.RevokeDeviceUseCase;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.service.AdminFinancialCaseApplicationService;
import com.ticketing.reporting.application.ReportExportAudit;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.shared.infrastructure.audit.relay.AuditRelay;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WP12-05 on real PostgreSQL (Testcontainers, random ports, isolated from every shared Development resource): the Ticketing source ledger,
 * transactional recording, transition idempotency, relay leasing, sanitization and the business-action to audit-event coverage.
 */
@TestPropertySource(properties = "ticketing.payment.allow-force-outcome=true")
class Wp1205AuditIT extends AdmissionITSupport {
    // WP12-11: executed (action|outcome) observations of this class, written once at the end; the coverage matrix is built from this file, not from names in sources
    private static final java.util.Set<String> OBSERVED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @AfterEach
    void observeAuditPairs() {
        OBSERVED.addAll(jdbc.queryForList("SELECT DISTINCT envelope->>'action' || '|' || (envelope->>'outcome') FROM audit_source_event WHERE envelope->>'action' IS NOT NULL AND envelope->>'outcome' IS NOT NULL", String.class));
    }

    @AfterAll
    static void writeObservedAuditPairs() throws java.io.IOException {
        java.nio.file.Files.writeString(java.nio.file.Path.of("target", "audit-coverage-observed.txt"), String.join("\n", new java.util.TreeSet<>(OBSERVED)) + "\n");
    }


    private static final String BUYER = "audit-buyer@example.com";

    @Autowired AuditPort audit;
    @Autowired AuditRefusals refusals;
    @Autowired com.ticketing.catalog.application.port.RefundReservationUseCase refundUseCase;
    @Autowired com.ticketing.catalog.application.port.ResendTicketUseCase resendUseCase;
    @Autowired com.ticketing.catalog.application.port.WaitlistUseCase waitlistUseCase;
    @Autowired com.ticketing.catalog.application.service.WaitlistPromotionService waitlistPromotion;
    @Autowired com.ticketing.shared.web.AccessDeniedAuditor accessDenied;
    @Autowired ReportExportAudit exportAudit;
    @Autowired PlatformTransactionManager tm;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired CancelReservationUseCase cancelReservation;
    @Autowired TransferTicketUseCase transfer;
    @Autowired VoidTicketUseCase voidTicket;
    @Autowired RevokeDeviceUseCase revoke;
    @Autowired ManageCouponsUseCase coupons;
    @Autowired FinancialCasePort cases;
    @Autowired AdminFinancialCaseApplicationService caseActions;

    private List<String> events(String action, Object resourceId) {
        return jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = ? AND envelope->'resource'->>'id' = ? ORDER BY source_seq",
                String.class, action, String.valueOf(resourceId)).stream().map(e -> e.replace("\": ", "\":")).toList(); // jsonb::text pads with spaces
    }

    private long total() {
        return count("SELECT count(*) FROM audit_source_event");
    }

    private void verifyAllStored() {
        EnvelopeVerifier v = EnvelopeVerifier.defaultVerifier(32768);
        for (String e : jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class)) {
            v.verify(e); // schema + allowlist(+delta) + fingerprint, exactly what the central ingest will check
        }
        assertThat(count("SELECT count(*) FROM audit_source_event e LEFT JOIN audit_delivery_state d USING (event_id) WHERE d.event_id IS NULL")).isZero();
    }

    private Ticket paidTicket(long price) {
        UUID eventId = newEvent();
        var type = createTicketType.createTicketType(new com.ticketing.catalog.application.port.CreateTicketTypeCommand(eventId, "GA", price, 20,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
        var r = reserve.reserveTickets(new ReserveTicketCommand(BUYER, type.getTicketTypeId(), 1, "Buyer", "audit-holder@example.com"));
        pay.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, r.reservationId(), "COMPLETED"));
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));
        return r.tickets().get(0);
    }

    @Test
    void catalogEventsAreRecordedInTheBusinessTransactionAndAreContractValid() {
        UUID eventId = newEvent();
        var type = newType(eventId, 1);
        var created = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, "TOPSECRET10", CouponType.PERCENT, 10, null, 5, null, null, ORG));
        coupons.setActive(eventId, created.getCouponId(), false);
        coupons.setActive(eventId, created.getCouponId(), false); // same state: not a change
        ticket(eventId, type.getTicketTypeId());
        cancel(eventId);
        cancel(eventId); // idempotent retry

        assertThat(events("EVENT_CREATED", eventId)).hasSize(1);
        assertThat(events("EVENT_PUBLISHED", eventId)).hasSize(1); // created PUBLISHED by default
        assertThat(events("TICKET_TYPE_CREATED", type.getTicketTypeId())).hasSize(1);
        assertThat(events("COUPON_CREATED", created.getCouponId())).hasSize(1);
        assertThat(events("COUPON_UPDATED", created.getCouponId())).hasSize(1);
        assertThat(events("GUESTS_INVITED", eventId)).hasSize(1);
        assertThat(events("EVENT_CANCELLED", eventId)).hasSize(1);
        assertThat(jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class)).noneMatch(e -> e.contains("TOPSECRET10"));
        verifyAllStored();
    }

    @Test
    void anEventFieldUpdateIsAuditedAsEventUpdatedSuccessWithTheChangedFieldNamesOnly() {
        UUID eventId = newEvent();
        updateEvent.updateEvent(new com.ticketing.catalog.application.port.UpdateEventCommand(eventId, "Renamed audit event", null, null, null, null, null,
                null, null, null, null, false, null, ORG));
        List<String> ev = events("EVENT_UPDATED", eventId);
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0)).contains("\"outcome\":\"SUCCESS\"").contains("changed_fields").doesNotContain("venue closed");
        verifyAllStored();
    }

    @Test
    void refusedStatusChangesAndTransfersAreAuditedAsDeniedWithClosedReasonCodes() {
        UUID eventId = UUID.randomUUID();
        UUID ticketId = UUID.randomUUID();
        for (String action : List.of("EVENT_PUBLISHED", "EVENT_CANCELLED")) {
            assertThatThrownBy(() -> refusals.around(action, "EVENT", eventId, eventId, () -> {
                throw new com.ticketing.shared.web.error.ManagementForbiddenException("not your event");
            })).isInstanceOf(com.ticketing.shared.web.error.ManagementForbiddenException.class);
            assertThat(events(action, eventId)).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"DENIED\"") && e.contains("FORBIDDEN") && !e.contains("not your event"));
        }
        assertThatThrownBy(() -> refusals.around("TICKET_TRANSFERRED", "TICKET", ticketId, null, () -> {
            throw new com.ticketing.catalog.domain.exception.TicketNotTransferableException(com.ticketing.catalog.domain.exception.TicketNotTransferableException.TRANSFER_CLOSED, "closed");
        })).isInstanceOf(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class);
        assertThat(events("TICKET_TRANSFERRED", ticketId)).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"DENIED\"") && e.contains("TRANSFER_CLOSED"));
        verifyAllStored();
    }

    @Test
    void aRolledBackBusinessTransactionLeavesNoAuditEventAndRecorderGuardsHold() {
        long before = total();
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            newEvent();
            throw new IllegalStateException("business failure after the audited write");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(total()).isEqualTo(before);

        AuditFact fact = AuditFact.success("EVENT_PUBLISHED", audit.currentActor(), "EVENT", UUID.randomUUID()).build();
        assertThatThrownBy(() -> audit.record(fact)).isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class); // MANDATORY: no silent own tx
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> audit.recordDurably(fact)))
                .isInstanceOf(IllegalStateException.class); // never a second connection while one is held
        assertThat(total()).isEqualTo(before);
    }

    @Test
    void mockPaymentReservationAndTicketLifecycleAreAudited() {
        UUID eventId = newEvent();
        var type = createTicketType.createTicketType(new com.ticketing.catalog.application.port.CreateTicketTypeCommand(eventId, "GA", 5000, 20,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
        var ok = reserve.reserveTickets(new ReserveTicketCommand(BUYER, type.getTicketTypeId(), 1, "Buyer", "h1@example.com"));
        var bad = reserve.reserveTickets(new ReserveTicketCommand(BUYER, type.getTicketTypeId(), 1, "Buyer", "h2@example.com"));
        var paid = pay.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, ok.reservationId(), "COMPLETED"));
        var declined = pay.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, bad.reservationId(), "FAILED"));
        confirm.confirmReservation(new ConfirmReservationCommand(ok.reservationId()));
        confirm.confirmReservation(new ConfirmReservationCommand(ok.reservationId())); // redelivery
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(bad.reservationId(), "payment failed: declined"))).isEqualTo(CancelOutcome.CANCELLED);
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(bad.reservationId(), "payment failed: declined"))).isEqualTo(CancelOutcome.NOTHING_TO_RELEASE);

        assertThat(events("RESERVATION_CREATED", ok.reservationId())).hasSize(1);
        assertThat(events("PAYMENT_CAPTURED_OR_CONFIRMED", paid.getPaymentRequestId())).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"SUCCESS\""));
        assertThat(events("PAYMENT_CAPTURED_OR_CONFIRMED", declined.getPaymentRequestId())).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"FAILURE\""));
        assertThat(events("RESERVATION_CONFIRMED", ok.reservationId())).hasSize(1);
        assertThat(events("TICKET_ISSUED", ok.tickets().get(0).getTicketId())).hasSize(1);
        assertThat(events("RESERVATION_EXPIRED_OR_CANCELLED", bad.reservationId())).hasSize(1).allMatch(e -> e.contains("PAYMENT_FAILED"));

        Ticket t = ok.tickets().get(0);
        var moved = transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), BUYER, "recipient-secret@example.com", "R"));
        assertThat(events("TICKET_TRANSFERRED", t.getTicketId())).hasSize(1);
        assertThat(events("TICKET_ISSUED", moved.getTicketId())).hasSize(1);
        voidTicket.voidTicket(new VoidTicketCommand(moved.getTicketId(), TicketStatus.VOID, "customer asked", "admin@example.com"));
        assertThat(events("TICKET_VOIDED", moved.getTicketId())).hasSize(1);
        assertThat(jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class))
                .noneMatch(e -> e.contains("recipient-secret") || e.contains("customer asked") || e.contains("h1@example.com") || (t.getQrPayload() != null && e.contains(t.getQrPayload())));
        verifyAllStored();
    }

    @Test
    void financialCaseEventsAreOnceOnlyAndCarryTheLegacyLink() {
        Ticket t = paidTicket(7000);
        UUID paymentId = jdbc.queryForObject("SELECT payment_request_id FROM payment_requests WHERE reservation_id = ?", UUID.class, t.getReservationId());
        var draft = new FinancialCasePort.CaseDraft(paymentId, t.getReservationId(), FinancialCasePort.UNRESOLVED_COLLECTION, "k1", "HIGH", "VNPAY_SANDBOX", "free text summary");
        assertThat(cases.open(draft)).isTrue();
        assertThat(cases.open(draft)).isFalse(); // dedup: no second case, no second event
        UUID caseId = cases.findForPayment(paymentId).get(0).caseId();
        assertThat(caseActions.acknowledge(caseId, "admin@example.com", "seen")).isTrue();
        assertThat(caseActions.acknowledge(caseId, "admin@example.com", "seen")).isFalse();
        caseActions.disposition(caseId, "RECORD_ACTION", "contacted customer, secret note", null, null, "admin@example.com");

        assertThat(events("FINANCIAL_CASE_OPENED", caseId)).hasSize(1);
        assertThat(events("FINANCIAL_CASE_ACKNOWLEDGED", caseId)).hasSize(1).allMatch(e -> e.contains("legacy_source") && e.contains("payment_dispositions"));
        assertThat(events("FINANCIAL_CASE_DISPOSITION", caseId)).hasSize(1).allMatch(e -> !e.contains("secret note") && !e.contains("free text"));
        // legacy evidence is untouched and still complete
        assertThat(count("SELECT count(*) FROM payment_dispositions WHERE case_id = ?", caseId)).isEqualTo(3);
        verifyAllStored();
    }

    @Test
    void deviceRevocationIsOneTransitionEventAndReplayAddsNothing() {
        UUID eventId = newEvent();
        var d = device(eventId).device();
        revoke.revokeDevice(new RevokeDeviceCommand(d.getDeviceId(), "first@example.com", UUID.randomUUID()));
        revoke.revokeDevice(new RevokeDeviceCommand(d.getDeviceId(), "second@example.com", UUID.randomUUID()));
        assertThat(events("DEVICE_REGISTERED", d.getDeviceId())).hasSize(1);
        assertThat(events("DEVICE_REVOKED", d.getDeviceId())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT revoked_by FROM checkin_devices WHERE device_id = ?", String.class, d.getDeviceId())).isEqualTo("first@example.com");
        assertThat(jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class)).noneMatch(e -> e.contains("api_key") || e.contains("apiKey"));
        verifyAllStored();
    }

    @Test
    void admissionOutcomesReplayAndConflictAreAuditedExactlyOnce() {
        var ticket = freshTicket(1);
        String key = globalKey();
        UUID idem = UUID.randomUUID();
        Instant at = Instant.now();
        var first = submitCheckin.submitCheckin(new SubmitCheckinCommand(key, ticket.getQrPayload(), idem, at));
        var replay = submitCheckin.submitCheckin(new SubmitCheckinCommand(key, ticket.getQrPayload(), idem, at));
        assertThat(replay.getIdempotencyKey()).isEqualTo(first.getIdempotencyKey());
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", idem)).isEqualTo(1);
        assertThat(events("ADMISSION_ACCEPTED", ticket.getTicketId())).hasSize(1);

        scan(key, ticket.getQrPayload()); // second scan of a single-entry ticket
        assertThat(events("ADMISSION_DUPLICATE", ticket.getTicketId())).hasSize(1);

        var other = freshTicket(1);
        SubmitCheckinCommand conflicting = new SubmitCheckinCommand(key, other.getQrPayload(), idem, at);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> submitCheckin.submitCheckin(conflicting)).isInstanceOf(com.ticketing.checkin.domain.exception.CheckinRequestConflictException.class);
        }
        assertThat(events("ADMISSION_IDEMPOTENCY_CONFLICT", other.getTicketId())).hasSize(1);
        assertThat(accepted(other.getTicketId())).isZero();

        scan("not-a-registered-key", other.getQrPayload());
        var unauth = events("ADMISSION_REJECTED_UNAUTHENTICATED", other.getTicketId());
        assertThat(unauth).hasSize(1).allMatch(e -> e.contains("\"type\":\"UNAUTHENTICATED\"") && e.contains("\"id\":null"));
        assertThat(jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class))
                .noneMatch(e -> e.contains(key) || e.contains(ticket.getQrPayload()) || e.contains("not-a-registered-key"));
        verifyAllStored();
    }

    /** WP12-11: ADMISSION_REJECTED (an authenticated device whose scan is refused for a ticket-side reason) had no executed assertion. */
    @Test
    void refusedScansFromARegisteredDeviceAreAuditedAsAdmissionRejectedWithTheClosedOutcomeAsReason() {
        String key = globalKey();
        var other = freshTicket(1);
        long before = count("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = 'ADMISSION_REJECTED'");
        scan(key, "this-is-not-a-signed-ticket-payload");
        assertThat(count("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = 'ADMISSION_REJECTED'")).isEqualTo(before + 1);
        String e = jdbc.queryForObject("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'ADMISSION_REJECTED' ORDER BY source_seq DESC LIMIT 1", String.class)
                .replace("\": ", "\":");
        assertThat(e).contains("\"outcome\":\"DENIED\"").contains("\"reasonCode\":\"INVALID_SIGNATURE\"").contains("\"type\":\"DEVICE\"")
                .doesNotContain("this-is-not-a-signed-ticket-payload").doesNotContain(key);
        assertThat(accepted(other.getTicketId())).isZero();
        verifyAllStored();
    }

    @Test
    void concurrentScansOfOneTicketYieldOneAcceptedRecordAndOneAcceptedEvent() throws Exception {
        var ticket = freshTicket(1);
        String key = globalKey();
        int n = 12;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                return scan(key, ticket.getQrPayload());
            }));
        }
        go.countDown();
        for (Future<?> f : fs) {
            f.get();
        }
        pool.shutdown();
        assertThat(accepted(ticket.getTicketId())).isEqualTo(1);
        assertThat(events("ADMISSION_ACCEPTED", ticket.getTicketId())).hasSize(1);
        assertThat(events("ADMISSION_DUPLICATE", ticket.getTicketId())).hasSize(n - 1);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE ticket_id = ?", ticket.getTicketId())).isEqualTo(n);
        verifyAllStored();
    }

    @Test
    void concurrentRecordingKeepsEventIdsAndSequencesUnique() throws Exception {
        long before = total();
        int n = 40;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<UUID>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fs.add(pool.submit(() -> audit.recordDurably(AuditFact.success("EVENT_PUBLISHED", audit.currentActor(), "EVENT", UUID.randomUUID()).build())));
        }
        for (Future<UUID> f : fs) {
            assertThat(f.get()).isNotNull();
        }
        pool.shutdown();
        assertThat(total() - before).isEqualTo(n);
        assertThat(count("SELECT count(DISTINCT source_seq) FROM audit_source_event")).isEqualTo(total());
        assertThat(count("SELECT count(DISTINCT event_id) FROM audit_source_event")).isEqualTo(total());
    }

    // ------------------------------------------------------------ WP12-06 closure: outcome verification of three SUCCESS events

    private com.fasterxml.jackson.databind.JsonNode only(String action, Object resourceId) throws Exception {
        List<String> rows = events(action, resourceId);
        assertThat(rows).as(action).hasSize(1);
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(rows.get(0));
    }

    @Test
    void refundingAReservationRecordsTicketRefundedOncePerIssuedTicketInTheSameTransactionAndReplayRecordsNothing() throws Exception {
        Ticket t = paidTicket(5000);
        assertThat(jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId())).isEqualTo("ISSUED");

        // a refund that is rolled back leaves the ticket ISSUED and records nothing (audit and state share one transaction)
        Ticket rolledBack = paidTicket(5000);
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            refundUseCase.refundReservation(rolledBack.getReservationId());
            throw new IllegalStateException("business failure after the refund");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, rolledBack.getTicketId())).isEqualTo("ISSUED");
        assertThat(events("TICKET_REFUNDED", rolledBack.getTicketId())).isEmpty();

        // the refund is a system consequence (payment listener / expiry job): run it on a worker thread, like those callers do
        java.util.concurrent.CompletableFuture.runAsync(() -> refundUseCase.refundReservation(t.getReservationId())).get();
        assertThat(jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId())).isEqualTo("REFUNDED");
        var e = only("TICKET_REFUNDED", t.getTicketId());
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("resource").get("type").asText()).isEqualTo("TICKET");
        assertThat(e.get("scope").get("eventId").asText()).isEqualTo(t.getEventId().toString());
        assertThat(e.get("before").get("status").asText()).isEqualTo("ISSUED");
        assertThat(e.get("after").get("status").asText()).isEqualTo("REFUNDED");
        assertThat(e.get("metadata").get("reservation_id").asText()).isEqualTo(t.getReservationId().toString());
        assertThat(e.get("actor").get("type").asText()).isEqualTo("SYSTEM"); // no request: the refund consequence is system driven
        String qr = jdbc.queryForObject("SELECT qr_payload FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId());
        if (qr != null) {
            assertThat(e.toString()).doesNotContain(qr);
        }
        // the transition id is deterministic: a replay (REFUNDED is terminal) neither changes the ticket nor records again
        long before = total();
        refundUseCase.refundReservation(t.getReservationId());
        assertThat(events("TICKET_REFUNDED", t.getTicketId())).hasSize(1);
        assertThat(total()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state d JOIN audit_source_event s USING (event_id) WHERE s.envelope->>'action' = 'TICKET_REFUNDED' AND d.status = 'PENDING'", Long.class)).isGreaterThanOrEqualTo(1);
        verifyAllStored();
    }

    @Test
    void resendingATicketRecordsTicketResentWithTheRequesterRoleOnlyWhenTheRequestIsAcceptedAndNeverCopiesTheCredential() throws Exception {
        Ticket t = paidTicket(5000);
        long outboxBefore = count("SELECT count(*) FROM outbox_events WHERE event_type = 'ticket-resend-requested'");
        // authenticated owner: the actor identity comes from the verified token, never from the email
        UUID uid = UUID.randomUUID();
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "none").subject(BUYER).claim("uid", uid.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,
                        List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER"))));
        try {
            resendUseCase.resendTicket(t.getTicketId(), BUYER, false);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_type = 'ticket-resend-requested'")).isEqualTo(outboxBefore + 1);
        var e = only("TICKET_RESENT", t.getTicketId());
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("actor").get("type").asText()).isEqualTo("USER");
        assertThat(e.get("actor").get("id").asText()).isEqualTo(uid.toString());
        assertThat(e.get("resource").get("type").asText()).isEqualTo("TICKET");
        assertThat(e.get("scope").get("eventId").asText()).isEqualTo(t.getEventId().toString());
        assertThat(e.get("metadata").get("requester_role").asText()).isEqualTo("OWNER");
        assertThat(e.toString()).doesNotContain(BUYER).doesNotContain("audit-holder@example.com");
        String qr = jdbc.queryForObject("SELECT qr_payload FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId());
        assertThat(qr).as("the issued ticket carries a signed QR").isNotNull();
        assertThat(e.toString()).doesNotContain(qr);
        // an admin request is a separate accepted request with its own role marker
        resendUseCase.resendTicket(t.getTicketId(), "admin@example.com", true);
        assertThat(events("TICKET_RESENT", t.getTicketId())).hasSize(2).anyMatch(x -> x.contains("\"requester_role\":\"ADMIN\""));
        // a refused request (not resendable) records nothing and enqueues nothing
        Ticket voided = paidTicket(5000);
        voidTicket.voidTicket(new VoidTicketCommand(voided.getTicketId(), TicketStatus.VOID, "x", "admin@example.com"));
        long before = total();
        assertThatThrownBy(() -> resendUseCase.resendTicket(voided.getTicketId(), BUYER, false)).isInstanceOf(RuntimeException.class);
        assertThat(events("TICKET_RESENT", voided.getTicketId())).isEmpty();
        assertThat(total()).isEqualTo(before);
        // audit and outbox request share the business transaction: a rollback leaves neither
        Ticket other = paidTicket(5000);
        long ob = count("SELECT count(*) FROM outbox_events WHERE event_type = 'ticket-resend-requested'");
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            resendUseCase.resendTicket(other.getTicketId(), BUYER, false);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(events("TICKET_RESENT", other.getTicketId())).isEmpty();
        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_type = 'ticket-resend-requested'")).isEqualTo(ob);
        verifyAllStored();
    }

    @Test
    void waitlistJoinOfferAndLeaveEachRecordOneWaitlistEntryChangedWithTheStatusTransition() throws Exception {
        UUID eventId = newEvent();
        var type = createTicketType.createTicketType(new com.ticketing.catalog.application.port.CreateTicketTypeCommand(eventId, "WL", 0, 1,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
        var held = reserve.reserveTickets(new ReserveTicketCommand("holder-wl@example.com", type.getTicketTypeId(), 1, "Holder", "holder-wl@example.com")); // takes the only unit
        var joined = waitlistUseCase.join(new com.ticketing.catalog.application.port.WaitlistUseCase.JoinWaitlistCommand("wl-owner@example.com", type.getTicketTypeId(), 1, "W", "wl-owner@example.com"));
        var e = only("WAITLIST_ENTRY_CHANGED", joined.getEntryId());
        assertThat(e.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(e.get("resource").get("type").asText()).isEqualTo("WAITLIST_ENTRY");
        assertThat(e.get("scope").get("eventId").asText()).isEqualTo(eventId.toString());
        assertThat(e.get("after").get("status").asText()).isEqualTo("WAITING");
        assertThat(e.get("metadata").get("ticket_type_id").asText()).isEqualTo(type.getTicketTypeId().toString());
        assertThat(e.toString()).doesNotContain("wl-owner@example.com");

        // a refused join (already on the list) records nothing and changes nothing
        long before = total();
        assertThatThrownBy(() -> waitlistUseCase.join(new com.ticketing.catalog.application.port.WaitlistUseCase.JoinWaitlistCommand("wl-owner@example.com", type.getTicketTypeId(), 1, "W", "wl-owner@example.com")))
                .isInstanceOf(RuntimeException.class);
        assertThat(total()).isEqualTo(before);

        // leave: WAITING -> CANCELLED is a second, distinct event with before/after
        waitlistUseCase.leave(joined.getEntryId(), "wl-owner@example.com");
        var changes = events("WAITLIST_ENTRY_CHANGED", joined.getEntryId());
        assertThat(changes).hasSize(2);
        var leave = new com.fasterxml.jackson.databind.ObjectMapper().readTree(changes.get(1));
        assertThat(leave.get("before").get("status").asText()).isEqualTo("WAITING");
        assertThat(leave.get("after").get("status").asText()).isEqualTo("CANCELLED");
        // leaving a second time is refused and adds nothing
        assertThatThrownBy(() -> waitlistUseCase.leave(joined.getEntryId(), "wl-owner@example.com")).isInstanceOf(RuntimeException.class);
        assertThat(events("WAITLIST_ENTRY_CHANGED", joined.getEntryId())).hasSize(2);

        // promotion (offer): a second entry gets an OFFERED transition once capacity returns
        var second = waitlistUseCase.join(new com.ticketing.catalog.application.port.WaitlistUseCase.JoinWaitlistCommand("wl-second@example.com", type.getTicketTypeId(), 1, "S", "wl-second@example.com"));
        cancelReservation.cancelReservation(new CancelReservationCommand(held.reservationId(), "released")); // capacity returns through the business path
        assertThat(waitlistPromotion.promote(second.getEntryId())).isTrue();
        var offered = events("WAITLIST_ENTRY_CHANGED", second.getEntryId());
        assertThat(offered).hasSize(2);
        var o = new com.fasterxml.jackson.databind.ObjectMapper().readTree(offered.get(1));
        assertThat(o.get("before").get("status").asText()).isEqualTo("WAITING");
        assertThat(o.get("after").get("status").asText()).isEqualTo("OFFERED");
        verifyAllStored();
    }

    @Test
    void everyMappedRouteIsAuditedAsDeniedWithTheRightActionAndAnUnmappedOneIsNot() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        String[][] table = {
                {"POST", "/api/event", "EVENT_CREATED", null},
                {"PATCH", "/api/event/" + a, "EVENT_UPDATED", a.toString()},
                {"POST", "/api/event/" + a + "/ticket-types", "TICKET_TYPE_CREATED", null},
                {"PATCH", "/api/ticket/" + a + "/status", "TICKET_VOIDED", a.toString()},
                {"POST", "/api/manage/events/" + a + "/coupons", "COUPON_CREATED", null},
                {"PATCH", "/api/manage/events/" + a + "/coupons/" + b, "COUPON_UPDATED", b.toString()},
                {"POST", "/api/manage/event-images", "EVENT_IMAGE_UPLOADED", null},
                {"POST", "/api/manage/events/" + a + "/guests", "GUESTS_INVITED", a.toString()},
                {"POST", "/api/checkin/devices", "DEVICE_REGISTERED", null},
                {"PATCH", "/api/checkin/devices/" + a + "/revoke", "DEVICE_REVOKED", a.toString()},
                {"POST", "/api/payment/requests/" + a + "/refund", "PAYMENT_REFUND_REQUESTED", a.toString()},
                {"POST", "/api/admin/payments/financial-cases/" + a + "/acknowledge", "FINANCIAL_CASE_ACKNOWLEDGED", a.toString()},
                {"POST", "/api/admin/payments/financial-cases/" + a + "/dispositions", "FINANCIAL_CASE_DISPOSITION", a.toString()},
                {"GET", "/api/manage/events/" + a + "/attendees.csv", "REPORT_EXPORTED", a.toString()},
                {"GET", "/api/manage/events/" + a + "/payments.csv", "REPORT_EXPORTED", a.toString()}};
        long before = total();
        for (String[] row : table) {
            accessDenied.accessDenied(new org.springframework.mock.web.MockHttpServletRequest(row[0], row[1]));
        }
        assertThat(total()).isEqualTo(before + table.length);
        for (String[] row : table) {
            long n = count("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = '" + row[2] + "' AND envelope->>'outcome' = 'DENIED' AND envelope->>'reasonCode' = 'ACCESS_DENIED'");
            assertThat(n).as(row[2]).isGreaterThanOrEqualTo(1);
        }
        accessDenied.accessDenied(new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/manage/events/" + a + "/report"));
        assertThat(total()).as("read-only JSON report is never audited").isEqualTo(before + table.length);
        verifyAllStored();
    }

    @Test
    void reservationRefusalsAreRecordedAsDeniedWithClosedReasonCodes() {
        long before = count("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = 'RESERVATION_CREATED' AND envelope->>'outcome' = 'DENIED'");
        assertThatThrownBy(() -> refusals.around("RESERVATION_CREATED", "RESERVATION", null, null, () -> {
            throw new com.ticketing.catalog.domain.exception.TooManyActiveReservationsException(3);
        })).isInstanceOf(com.ticketing.catalog.domain.exception.TooManyActiveReservationsException.class);
        assertThatThrownBy(() -> refusals.around("RESERVATION_CREATED", "RESERVATION", null, null, () -> {
            throw new com.ticketing.catalog.domain.exception.EmailNotVerifiedException();
        })).isInstanceOf(com.ticketing.catalog.domain.exception.EmailNotVerifiedException.class);
        var rows = jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'RESERVATION_CREATED' AND envelope->>'outcome' = 'DENIED' ORDER BY source_seq", String.class);
        assertThat(rows).hasSize((int) before + 2);
        assertThat(rows.get(rows.size() - 2)).contains("ACTIVE_RESERVATION_LIMIT");
        assertThat(rows.get(rows.size() - 1)).contains("EMAIL_NOT_VERIFIED");
        verifyAllStored();
    }

    @Test
    void accessDeniedIsAuditedForMappedMutatingRoutesOnlyAndNeverThrows() {
        UUID id = UUID.randomUUID();
        var patch = new org.springframework.mock.web.MockHttpServletRequest("PATCH", "/api/ticket/" + id + "/status");
        accessDenied.accessDenied(patch);
        accessDenied.accessDenied(new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/ticket/" + id + "/status"));
        accessDenied.accessDenied(new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/admin/unknown"));
        assertThat(events("TICKET_VOIDED", id)).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"DENIED\"") && e.contains("ACCESS_DENIED") && !e.contains("/api/"));
        verifyAllStored();
    }

    @Test
    void refusalsAreRecordedAsDeniedWithClosedReasonCodesAndOtherErrorsAreNot() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> refusals.around("TICKET_VOIDED", "TICKET", id, null, () -> {
            throw new TicketNotFoundException(id);
        })).isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() -> refusals.around("TICKET_VOIDED", "TICKET", id, null, () -> {
            throw new IllegalArgumentException("not a refusal");
        })).isInstanceOf(IllegalArgumentException.class);
        var denied = events("TICKET_VOIDED", id);
        assertThat(denied).hasSize(1).allMatch(e -> e.contains("\"outcome\":\"DENIED\"") && e.contains("NOT_FOUND_OR_NOT_PERMITTED"));
        UUID eventId = UUID.randomUUID();
        exportAudit.recordExport(eventId, "ATTENDEES");
        assertThat(events("REPORT_EXPORTED", eventId)).hasSize(1).allMatch(e -> e.contains("ATTENDEES") && e.contains("\"format\":\"CSV\""));
        verifyAllStored();
    }

    @Test
    void relayClaimsOutsideTransactionsRecoversExpiredLeasesAndFencesStaleTokens() {
        UUID id = audit.recordDurably(AuditFact.success("EVENT_PUBLISHED", audit.currentActor(), "EVENT", UUID.randomUUID()).build());
        List<String> sent = new CopyOnWriteArrayList<>();
        List<String> keys = new CopyOnWriteArrayList<>();
        AuditRelay relay = new AuditRelay(jdbc, tm, (topic, key, value) -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); // no connection or lock across the network call
            keys.add(key);
            sent.add(value);
        }, "audit.events.ticketing.v1", 500, Duration.ofSeconds(60), Duration.ofSeconds(1), Duration.ofSeconds(8), null);

        // worker A claims and "crashes" before sending; the lease then expires
        var a = relay.claim("worker-a").stream().filter(c -> c.eventId().equals(id)).findFirst().orElseThrow();
        assertThat(relay.claim("worker-b").stream().anyMatch(c -> c.eventId().equals(id))).isFalse(); // lease still running
        jdbc.update("UPDATE audit_delivery_state SET lease_expires_at = now() - interval '1 second' WHERE event_id = ?", id);
        var b = relay.claim("worker-b").stream().filter(c -> c.eventId().equals(id)).findFirst().orElseThrow();
        assertThat(b.claimToken()).isNotEqualTo(a.claimToken());
        assertThat(relay.acknowledge(a)).isFalse(); // stale token cannot acknowledge
        assertThat(relay.fail(a, "x")).isFalse();
        assertThat(relay.acknowledge(b)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM audit_delivery_state WHERE event_id = ?", String.class, id)).isEqualTo("PUBLISHED");

        // a publish failure returns the row to PENDING with backoff and a bounded error code; the next pass publishes it
        UUID second = audit.recordDurably(AuditFact.success("EVENT_PUBLISHED", audit.currentActor(), "EVENT", UUID.randomUUID()).build());
        boolean[] failing = {true};
        AuditRelay flaky = new AuditRelay(jdbc, tm, (topic, key, value) -> {
            if (failing[0] && value.contains(second.toString())) {
                throw new IllegalStateException("broker down");
            }
            sent.add(value);
            keys.add(key);
        }, "audit.events.ticketing.v1", 500, Duration.ofSeconds(60), Duration.ofSeconds(1), Duration.ofSeconds(8), null);
        flaky.runOnce("worker-c");
        var row = jdbc.queryForMap("SELECT status, attempts, last_error FROM audit_delivery_state WHERE event_id = ?", second);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat((Integer) row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).isEqualTo("IllegalStateException");
        failing[0] = false;
        jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE event_id = ?", second);
        flaky.runOnce("worker-c");
        assertThat(jdbc.queryForObject("SELECT status FROM audit_delivery_state WHERE event_id = ?", String.class, second)).isEqualTo("PUBLISHED");
        assertThat(sent.stream().filter(s -> s.contains(second.toString()))).hasSize(1);
        assertThat(keys).allMatch(k -> k.startsWith("EVENT|"));
    }

    @Test
    void sourceEventsCannotBeAlteredOrRemoved() {
        UUID id = audit.recordDurably(AuditFact.success("EVENT_PUBLISHED", audit.currentActor(), "EVENT", UUID.randomUUID()).build());
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_source_event SET fingerprint = repeat('0', 64) WHERE event_id = ?", id)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_source_event WHERE event_id = ?", id)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE audit_source_event CASCADE")).hasMessageContaining("append-only");
    }
}
