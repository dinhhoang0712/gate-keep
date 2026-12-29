package com.ticketing;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.ListTicketsForEventUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TicketAvailabilityUseCase;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.infrastructure.scheduling.ExpireReservationsJob;
import com.ticketing.catalog.web.dto.TicketResponse;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.service.PaymentCapabilities;
import com.ticketing.payment.application.service.PaymentRefundApplicationService;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.port.TicketUsagePort;
import com.ticketing.support.LockOrderProbe;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * BATCH-06 final-closure assertions on real PostgreSQL + real Kafka (Testcontainers; the global isolation guard fails the context
 * if it ever points at a Development endpoint): event-cancellation matrix (SUP-EC), D-15 device replacement, lock-order evidence,
 * replay, status accuracy, QR claim content and the disabled-provider baseline.
 */
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import({TestcontainersConfiguration.class, Batch06LifecycleIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ticketing.payment.allow-force-outcome=true",
        "ticketing.transfer.cutoff-minutes-before-start=0"
})
class Batch06ClosureIT {

    private static final String ORG = "organizer@example.com";

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired GetTicketUseCase getTicket;
    @Autowired TransferTicketUseCase transfer;
    @Autowired InviteGuestsUseCase invite;
    @Autowired RegisterDeviceUseCase registerDevice;
    @Autowired VoidTicketUseCase voidTicket;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired CancelReservationUseCase cancelReservation;
    @Autowired ExpireReservationsJob expireJob;
    @Autowired ListTicketsForEventUseCase listForEvent;
    @Autowired TicketAvailabilityUseCase availability;
    @Autowired PaymentRequestRepositoryPort payments;
    @Autowired PaymentCapabilities capabilities;
    @Autowired org.springframework.beans.factory.ObjectProvider<PaymentRefundApplicationService> refunds;
    @Autowired TicketUsagePort usage;
    @Autowired Environment env;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    // ------------------------------------------------------------------------------------------------------ fixtures

    private UUID newEvent() {
        return createEvent.createEvent(new CreateEventCommand("B06C event " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
    }

    private TicketType newType(UUID eventId, int quota, long price, int bundle) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), price, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, bundle));
    }

    private ReservationResult hold(TicketType type, String owner, int qty) {
        return reserve.reserveTickets(new ReserveTicketCommand(owner, type.getTicketTypeId(), qty, "Holder", owner, null));
    }

    /** MOCK order paid through the real flow (outbox -> Kafka -> consumer): every ticket of the reservation ISSUED. */
    private ReservationResult paidMockOrder(TicketType type, String owner, int qty) {
        ReservationResult r = hold(type, owner, qty);
        pay.createPaymentRequest(new CreatePaymentRequestCommand(owner, r.reservationId(), "COMPLETED"));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                r.tickets().forEach(t -> assertThat(status(t.getTicketId())).isEqualTo("ISSUED")));
        return r;
    }

    private void cancel(UUID eventId) {
        updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, "venue closed", ORG));
    }

    private String status(UUID ticketId) { return jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticketId); }

    private long count(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    private String fingerprintOfTicketsAndPayments(UUID eventId) {
        return jdbc.queryForObject("SELECT md5(coalesce((SELECT string_agg(concat_ws('|',ticket_id,status,owner_email,reservation_id,transfer_count,"
                + "transferred_from,root_ticket_id,(qr_payload is not null)), ';' ORDER BY ticket_id) FROM tickets WHERE event_id = ?),'')"
                + "|| coalesce((SELECT string_agg(concat_ws('|',payment_request_id,status,amount_cents,provider,refund_state,refund_request_id,refunded_at is null), ';' "
                + "ORDER BY payment_request_id) FROM payment_requests WHERE reservation_id IN (SELECT reservation_id FROM tickets WHERE event_id = ?)),''))",
                String.class, eventId, eventId);
    }

    private static String codeOf(Throwable t) { return t instanceof TicketNotTransferableException e ? e.getCode() : t.getClass().getSimpleName(); }

    // ------------------------------------------------------------------------------------------------------ SUP-EC

    @Test
    void TC_EC_01_cancelBeforePaymentReleasesTheHoldAndOpensNoFinancialCase() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000, 1);
        ReservationResult r = hold(type, "unpaid@example.com", 2);
        assertThat(count("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId())).isEqualTo(2);

        cancel(eventId);
        expireJob.expireStaleReservations();

        r.tickets().forEach(t -> assertThat(status(t.getTicketId())).isEqualTo("CANCELLED"));
        assertThat(count("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId())).as("hold released").isZero();
        assertThat(count("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId())).isZero();
        assertThat(count("SELECT count(*) FROM payment_requests WHERE reservation_id = ?", r.reservationId())).isZero();
        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE reservation_id = ?", r.reservationId())).as("no case").isZero();
    }

    @Test
    void TC_EC_02_aPaymentPendingAtCancellationIsReconciledAndBecomesARefundObligationWhenItIsCaptured() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000, 1);
        ReservationResult r = hold(type, "pending@example.com", 1);
        PaymentRequest p = payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(r.reservationId())
                .amountCents(r.totalCents()).status(PaymentStatus.PENDING).provider("MOCK").createdAt(Instant.now()).build());
        cancel(eventId);
        // still protected while pending: the hold is not released and no case exists yet
        expireJob.expireStaleReservations();
        assertThat(status(r.tickets().get(0).getTicketId())).isEqualTo("RESERVED");
        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE reservation_id = ?", r.reservationId())).isZero();

        // the payment is captured after the cancellation (late settlement) and the consumer sees payment-completed
        jdbc.update("UPDATE payment_requests SET status = 'COMPLETED', completed_at = now() WHERE payment_request_id = ?", p.getPaymentRequestId());
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));

        assertThat(jdbc.queryForObject("SELECT status FROM payment_requests WHERE payment_request_id = ?", String.class, p.getPaymentRequestId())).isEqualTo("REFUND_REQUIRED");
        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE payment_request_id = ? AND case_type = 'REFUND_REQUIRED_OBLIGATION' AND state <> 'CLOSED'",
                p.getPaymentRequestId())).isEqualTo(1);
        assertThat(status(r.tickets().get(0).getTicketId())).as("no admission right granted").isEqualTo("RESERVED");
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND qr_payload IS NOT NULL", r.reservationId())).isZero();
    }

    @Test
    void TC_EC_05_aCancellationAfterATransferKeepsTheCaseOnTheOriginalPaymentAndOnlyTheCurrentTicketIsValid() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000, 1);
        ReservationResult r = paidMockOrder(type, "buyer@example.com", 1);
        UUID original = r.tickets().get(0).getTicketId();
        UUID paymentId = jdbc.queryForObject("SELECT payment_request_id FROM payment_requests WHERE reservation_id = ?", UUID.class, r.reservationId());
        Ticket first = transfer.transferTicket(new TransferTicketCommand(original, "buyer@example.com", "second@example.com", "S"));

        cancel(eventId);

        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE case_type = 'CAPTURE_ON_CANCELLED_EVENT_ISSUED' AND payment_request_id = ?", paymentId))
                .as("one case, on the ORIGINAL payment").isEqualTo(1);
        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE reservation_id = ?", r.reservationId())).isEqualTo(1);
        assertThat(status(original)).as("history kept").isEqualTo("TRANSFERRED");
        assertThat(status(first.getTicketId())).as("only the current ticket of the lineage remains ISSUED").isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", original)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT owner_email FROM tickets WHERE ticket_id = ?", String.class, original)).isEqualTo("buyer@example.com");
        // the previous holder keeps its history but no ticket of the cancelled event can be transferred any more
        assertThatThrownBy(() -> transfer.transferTicket(new TransferTicketCommand(first.getTicketId(), "second@example.com", "x@example.com", "X")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo("EVENT_CANCELLED"));
    }

    @Test
    void TC_EC_08_TC_EC_09_cancellingAnEventNeverBulkUpdatesTicketsOrPaymentsAndNeverRestoresQuota() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 20, 50_000, 1);
        ReservationResult a = paidMockOrder(type, "a@example.com", 2);
        ReservationResult b = paidMockOrder(type, "b@example.com", 1);
        transfer.transferTicket(new TransferTicketCommand(b.tickets().get(0).getTicketId(), "b@example.com", "c@example.com", "C"));
        Ticket guest = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "g@example.com")), ORG)).get(0);
        var counters = jdbc.queryForMap("SELECT quota, reserved_count, issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId());
        String fingerprint = fingerprintOfTicketsAndPayments(eventId);

        cancel(eventId);

        assertThat(fingerprintOfTicketsAndPayments(eventId)).as("no ticket or payment row of the event changed by the cancellation").isEqualTo(fingerprint);
        assertThat(jdbc.queryForMap("SELECT quota, reserved_count, issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId()))
                .as("issued quota is not restored by a cancellation").isEqualTo(counters);
        assertThat(status(guest.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM payment_financial_cases WHERE reservation_id IN (?, ?)", a.reservationId(), b.reservationId())).isEqualTo(2);

        // the admin per-ticket VOID of a captured MOCK order does not restore quota either (no bulk, no refund)
        voidTicket.voidTicket(new VoidTicketCommand(a.tickets().get(0).getTicketId(), TicketStatus.VOID, "event cancelled - no charge", "admin@example.com"));
        assertThat(jdbc.queryForMap("SELECT quota, reserved_count, issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId())).isEqualTo(counters);
    }

    // ------------------------------------------------------------------------------------------------------ D-15

    @Test
    void TC_D15_06_aRevokedDeviceReplacedByAnActiveOneStillBlocksBecauseTheRevocationProvesNothing() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1);
        Ticket t = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "d15@example.com")), ORG)).get(0);
        registerDevice.registerDevice(new RegisterDeviceCommand("old gate", eventId, ORG));
        jdbc.update("UPDATE checkin_devices SET status = 'REVOKED', last_seen_at = now() - interval '2 days' WHERE event_id = ?", eventId);
        assertThat(usage.usageEstablishable(List.of(t.getTicketId()))).as("revoked only").isFalse();

        registerDevice.registerDevice(new RegisterDeviceCommand("replacement gate", eventId, ORG)); // new ACTIVE device for the same event
        assertThat(count("SELECT count(*) FROM checkin_devices WHERE event_id = ? AND status = 'REVOKED'", eventId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM checkin_devices WHERE event_id = ? AND status = 'ACTIVE'", eventId)).isEqualTo(1);
        assertThat(usage.usageEstablishable(List.of(t.getTicketId()))).as("old revoked + new active").isFalse();

        jdbc.update("UPDATE checkin_devices SET status = 'REVOKED' WHERE event_id = ?", eventId); // replacement revoked as well: still unproven
        assertThat(usage.usageEstablishable(List.of(t.getTicketId()))).as("both revoked").isFalse();
    }

    // ------------------------------------------------------------------------------------------------------ small assertions

    @Test
    void TC_TKT_05_S4_aRepeatedIdenticalTransferAfterSuccessIsRefusedAndNoSecondSuccessorIsCreated() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1);
        Ticket t = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "replay@example.com")), ORG)).get(0);
        TransferTicketCommand cmd = new TransferTicketCommand(t.getTicketId(), "replay@example.com", "new@example.com", "N");
        Ticket created = transfer.transferTicket(cmd);

        assertThatThrownBy(() -> transfer.transferTicket(cmd)).satisfies(e -> assertThat(codeOf(e)).isEqualTo("NOT_ISSUED"));

        assertThat(count("SELECT count(*) FROM tickets WHERE transferred_from = ?", t.getTicketId())).as("exactly one successor").isEqualTo(1);
        assertThat(status(t.getTicketId())).isEqualTo("TRANSFERRED");
        assertThat(status(created.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", t.getTicketId())).isEqualTo(1);
    }

    @Test
    void TC_TKT_07_03_theEventTicketListShowsTrueStatusesNeverAQrAndCountsOnlyTheCurrentTicketAsValid() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 10, 0, 1);
        Ticket issued = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "i@example.com")), ORG)).get(0);
        Ticket moved = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "m@example.com")), ORG)).get(0);
        Ticket voided = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("G", "v@example.com")), ORG)).get(0);
        Ticket successor = transfer.transferTicket(new TransferTicketCommand(moved.getTicketId(), "m@example.com", "n@example.com", "N"));
        voidTicket.voidTicket(new VoidTicketCommand(voided.getTicketId(), TicketStatus.VOID, "admin void", "admin@example.com"));
        jdbc.update("UPDATE tickets SET status = 'REFUNDED' WHERE ticket_id = ?", successor.getTicketId()); // a provider-confirmed refund's end state, set directly

        var page = listForEvent.listTicketsForEvent(eventId, PageRequest.of(0, 50));
        var av = availability.availabilityOf(page.getContent());
        Map<UUID, TicketResponse> byId = new java.util.HashMap<>();
        page.getContent().forEach(t -> byId.put(t.getTicketId(), TicketResponse.forManager(t, av.get(t.getTicketId()))));

        assertThat(byId.get(issued.getTicketId()).status()).isEqualTo("ISSUED");
        assertThat(byId.get(moved.getTicketId()).status()).isEqualTo("TRANSFERRED");
        assertThat(byId.get(voided.getTicketId()).status()).isEqualTo("VOID");
        assertThat(byId.get(successor.getTicketId()).status()).isEqualTo("REFUNDED");
        byId.values().forEach(r -> assertThat(r.qrPayload()).as("managers never receive a QR").isNull());
        long valid = page.getContent().stream().filter(t -> t.getStatus() == TicketStatus.ISSUED).count();
        assertThat(valid).as("only ISSUED tickets are counted valid").isEqualTo(1);
        byId.values().stream().filter(r -> !"ISSUED".equals(r.status()))
                .forEach(r -> assertThat(r.canTransfer()).as("a non-valid ticket advertises no capability").isFalse());
    }

    @Test
    void TC_QR_01_theSignedQrCarriesOnlyOpaqueIdentifiersAndTimesNeverPersonalData() throws Exception {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1);
        Ticket t = invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(), List.of(new Guest("Nguyen Van A", "pii.person@example.com")), ORG)).get(0);
        String qr = jdbc.queryForObject("SELECT qr_payload FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId());
        String[] parts = qr.split("\\.");
        assertThat(parts).as("<kid>.<claims>.<signature>").hasSize(3);
        String claimsJson = new String(Base64.getUrlDecoder().decode(parts[1]), java.nio.charset.StandardCharsets.UTF_8);
        var claims = new com.fasterxml.jackson.databind.ObjectMapper().readTree(claimsJson);
        Set<String> names = new java.util.TreeSet<>();
        claims.fieldNames().forEachRemaining(names::add);
        assertThat(names).as("only the documented claims").isSubsetOf("tid", "eid", "tt", "vf", "vu", "iat", "me");
        assertThat(names).contains("tid", "eid", "tt", "vf", "vu", "iat");
        assertThat(claims.get("tid").asText()).isEqualTo(t.getTicketId().toString());
        assertThat(claimsJson).doesNotContain("pii.person").doesNotContain("Nguyen").doesNotContain("@").doesNotContain("holder").doesNotContain("owner");
    }

    @Test
    void TC_XB_04_noVnpayInitiationRecoveryOrRefundIsEnabledAndTheRefundCommandDoesNotExist() {
        assertThat(capabilities.vnpayEnabled()).isFalse();
        assertThat(capabilities.vnpayInitiationEnabled()).isFalse();
        assertThat(capabilities.vnpayRecoveryEnabled()).isFalse();
        assertThat(env.getProperty("ticketing.payment.vnpay.refund-enabled", Boolean.class, false)).isFalse();
        assertThat(capabilities.snapshotFor("buyer@example.com").methods()).extracting(PaymentCapabilities.Method::code).doesNotContain("VNPAY");
        // with VNPay disabled the refund command does not even exist as a bean: no path can reach a provider
        assertThat(refunds.getIfAvailable()).isNull();
    }

    // ------------------------------------------------------------------------------------------------------ TC-CONC-LO-01 (lock order, controlled checkpoints)

    private record PathSpec(String name, List<String> sequence, List<String> probed) { }

    private final List<LockOrderProbe.Result> evidence = new ArrayList<>();

    private void probePath(PathSpec spec, java.util.function.Supplier<LockOrderProbe.Ctx> fixture, java.util.function.Function<LockOrderProbe.Ctx, Callable<Object>> action) throws Exception {
        LockOrderProbe probe = new LockOrderProbe(dataSource);
        for (String level : spec.probed()) {
            LockOrderProbe.Ctx ctx = fixture.get();
            LockOrderProbe.Result r = probe.probe(spec.name(), ctx, level, action.apply(ctx));
            evidence.add(r);
            Set<String> expected = LockOrderProbe.before(spec.sequence(), level);
            assertThat(new java.util.LinkedHashSet<>(r.heldByPath()))
                    .as("%s parked at %s: it must already hold exactly the earlier levels of its declared sequence %s", spec.name(), level, spec.sequence())
                    .isEqualTo(expected);
            assertThat(LockOrderProbe.monotone(new java.util.LinkedHashSet<>(r.heldByPath()), level))
                    .as("%s: held levels %s precede %s in the approved hierarchy %s", spec.name(), r.heldByPath(), level, LockOrderProbe.HIERARCHY).isTrue();
        }
        probe.write(Path.of("target", "lock-evidence", spec.name() + ".json"), evidence.stream().filter(e -> e.path().equals(spec.name())).toList());
    }

    private LockOrderProbe.Ctx twoTicketOrder(boolean cancelled) {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 10, 50_000, 2);
        String owner = "lock-" + UUID.randomUUID().toString().substring(0, 6) + "@example.com";
        ReservationResult r = paidMockOrder(type, owner, 1);
        UUID paymentId = jdbc.queryForObject("SELECT payment_request_id FROM payment_requests WHERE reservation_id = ?", UUID.class, r.reservationId());
        // the non-anchor ticket (second by id) is the one acted on, so the anchor row (L2) and the ticket row (T) are different rows
        UUID target = jdbc.queryForObject("SELECT ticket_id FROM tickets WHERE reservation_id = ? ORDER BY id DESC LIMIT 1", UUID.class, r.reservationId());
        UUID caseId = null;
        if (cancelled) {
            cancel(eventId);
            caseId = jdbc.queryForObject("SELECT case_id FROM payment_financial_cases WHERE reservation_id = ?", UUID.class, r.reservationId());
        }
        return new LockOrderProbe.Ctx(eventId, r.reservationId(), target, type.getTicketTypeId(), paymentId, caseId);
    }

    @Test
    void TC_CONC_LO_01_transferAcquiresGateEventReservationTicketThenTheAdvisoryScanLockInTheApprovedOrder() throws Exception {
        String owner = null;
        probePath(new PathSpec("transfer", List.of("G", "L1", "L2", "T", "L6"), List.of("G", "L1", "L2", "T", "L6")),
                () -> twoTicketOrder(false),
                ctx -> () -> transfer.transferTicket(new TransferTicketCommand(ctx.ticketId(), ownerOf(ctx), "new-" + UUID.randomUUID() + "@example.com", "N")));
    }

    private String ownerOf(LockOrderProbe.Ctx ctx) {
        return jdbc.queryForObject("SELECT owner_email FROM tickets WHERE ticket_id = ?", String.class, ctx.ticketId());
    }

    @Test
    void TC_CONC_LO_01_voidAcquiresGateEventReservationTicketAdvisoryScanLockThenTheFinancialCaseLeaf() throws Exception {
        // BATCH-08 D-B08-18: the manual void now takes the event admission gate (shared) and the event row first.
        probePath(new PathSpec("void", List.of("G", "L1", "L2", "T", "L6", "C"), List.of("G", "L1", "L2", "T", "L6", "C")),
                () -> twoTicketOrder(true),
                ctx -> () -> voidTicket.voidTicket(new VoidTicketCommand(ctx.ticketId(), TicketStatus.VOID, "lock-order probe", "admin@example.com")));
    }

    @Test
    void TC_CONC_LO_01_eventCancellationTakesTheGateExclusivelyThenTheEventRow() throws Exception {
        probePath(new PathSpec("cancel", List.of("G", "L1"), List.of("G", "L1")),
                () -> {
                    UUID eventId = newEvent();
                    TicketType type = newType(eventId, 5, 0, 1);
                    ReservationResult r = hold(type, "lo@example.com", 1);
                    return new LockOrderProbe.Ctx(eventId, r.reservationId(), r.tickets().get(0).getTicketId(), type.getTicketTypeId(), null, null);
                },
                ctx -> () -> { cancel(ctx.eventId()); return null; });
    }

    @Test
    void TC_CONC_LO_01_issuanceTakesGateEventReservationThenTheTicketTypeRow() throws Exception {
        probePath(new PathSpec("confirm", List.of("G", "L1", "L2", "L3"), List.of("G", "L1", "L2", "L3")),
                () -> {
                    UUID eventId = newEvent();
                    TicketType type = newType(eventId, 5, 50_000, 2);
                    ReservationResult r = hold(type, "lo2-" + UUID.randomUUID().toString().substring(0, 5) + "@example.com", 1);
                    // a captured payment row inserted directly: the consumer is not involved, only the confirm path is probed
                    PaymentRequest p = payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(r.reservationId())
                            .amountCents(r.totalCents()).status(PaymentStatus.COMPLETED).provider("MOCK").createdAt(Instant.now()).completedAt(Instant.now()).build());
                    UUID nonAnchor = jdbc.queryForObject("SELECT ticket_id FROM tickets WHERE reservation_id = ? ORDER BY id DESC LIMIT 1", UUID.class, r.reservationId());
                    return new LockOrderProbe.Ctx(eventId, r.reservationId(), nonAnchor, type.getTicketTypeId(), p.getPaymentRequestId(), null);
                },
                ctx -> () -> { confirm.confirmReservation(new ConfirmReservationCommand(ctx.reservationId())); return null; });
    }
}
