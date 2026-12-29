package com.ticketing;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.ManageCouponsUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.application.port.WaitlistUseCase;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.model.CouponType;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.domain.model.WaitlistStatus;
import com.ticketing.catalog.infrastructure.scheduling.ExpireReservationsJob;
import com.ticketing.catalog.infrastructure.scheduling.WaitlistPromotionJob;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.application.port.SubmitCheckinUseCase;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.reporting.application.EventReportService;
import com.ticketing.shared.application.port.TicketUsagePort;
import java.io.StringWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
/**
 * BATCH-06 mandatory local assertions on real PostgreSQL + Kafka (Testcontainers; guarded by TestInfrastructureIsolationGuard):
 * F6-09 non-financial disposition, F6-08 admission safety, void/transfer/check-in serialization, event cancellation vs transfer,
 * and the eight D-15 offline-uncertainty scenarios. Run: {@code ./mvnw verify -Pintegration-tests -Dit.test=Batch06LifecycleIT}.
 */
class Batch06LifecycleIT {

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
        @Bean NewTopic t8() { return new NewTopic("waitlist-offered", 1, (short) 1); }
        @Bean NewTopic t9() { return new NewTopic("email-verification-requested", 1, (short) 1); }
        @Bean NewTopic t10() { return new NewTopic("password-reset-requested", 1, (short) 1); }
    }

    private static final String ORG = "organizer@example.com";

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired GetTicketUseCase getTicket;
    @Autowired TransferTicketUseCase transfer;
    @Autowired InviteGuestsUseCase invite;
    @Autowired RegisterDeviceUseCase registerDevice;
    @Autowired SubmitCheckinUseCase submitCheckin;
    @Autowired VoidTicketUseCase voidTicket;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired TicketUsagePort usage;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    private UUID newEvent() {
        return createEvent.createEvent(new CreateEventCommand("B06 event " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
    }

    private TicketType newType(UUID eventId, int quota, long price, int maxEntries, int bundle) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), price, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), maxEntries, bundle));
    }

    private Ticket guestTicket(UUID eventId, UUID typeId, String owner) {
        return invite.inviteGuests(new InviteGuestsCommand(eventId, typeId, List.of(new Guest("G", owner)), ORG)).get(0);
    }

    private String globalDevice() {
        return registerDevice.registerDevice(new RegisterDeviceCommand("global gate", null, ORG)).plaintextApiKey();
    }

    private String eventDevice(UUID eventId) {
        return registerDevice.registerDevice(new RegisterDeviceCommand("event gate", eventId, ORG)).plaintextApiKey();
    }

    private CheckinOutcome scan(String key, String qr) {
        return submitCheckin.submitCheckin(new SubmitCheckinCommand(key, qr, UUID.randomUUID(), Instant.now())).getOutcome();
    }

    private void cancel(UUID eventId) {
        updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, "venue closed", ORG));
    }

    private String status(UUID ticketId) { return jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticketId); }

    private long count(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    private static String codeOf(Throwable t) { return t instanceof TicketNotTransferableException e ? e.getCode() : t.getClass().getSimpleName(); }

    // ------------------------------------------------------------------------------------------------ F6-09

    @Test
    void F6_09_voidingTheTicketsOfAMockOrderRecordsAuditedNonFinancialDispositionsAndNeverARefund() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 10, 50_000, 1, 2); // a pack of two tickets
        ReservationResult r = reserve.reserveTickets(new ReserveTicketCommand("buyer@example.com", type.getTicketTypeId(), 1, "B", "buyer@example.com", null));
        pay.createPaymentRequest(new CreatePaymentRequestCommand("buyer@example.com", r.reservationId(), "COMPLETED"));
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(45)).untilAsserted(() ->
                r.tickets().forEach(t -> assertThat(status(t.getTicketId())).isEqualTo("ISSUED")));
        assertThat(r.tickets()).hasSize(2);
        cancel(eventId); // opens CAPTURE_ON_CANCELLED_EVENT_ISSUED for the captured MOCK payment
        UUID caseId = jdbc.queryForObject("SELECT c.case_id FROM payment_financial_cases c JOIN payment_requests p USING (payment_request_id) WHERE p.reservation_id = ?", UUID.class, r.reservationId());
        long issuedBefore = count("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId());

        UUID first = r.tickets().get(0).getTicketId(), second = r.tickets().get(1).getTicketId();
        voidTicket.voidTicket(new VoidTicketCommand(first, TicketStatus.VOID, "event cancelled - no charge", "admin@example.com"));
        assertThat(jdbc.queryForObject("SELECT state FROM payment_financial_cases WHERE case_id = ?", String.class, caseId)).isEqualTo("ACTION_RECORDED");
        var d1 = jdbc.queryForMap("SELECT action, actor, actor_role, reason, evidence_type, evidence_reference, previous_state, new_state FROM payment_dispositions WHERE case_id = ? AND action = 'RECORD_ACTION'", caseId);
        assertThat(d1).containsEntry("actor", "admin@example.com").containsEntry("evidence_type", "TICKET_VOID")
                .containsEntry("evidence_reference", first.toString()).containsEntry("previous_state", "OPEN").containsEntry("new_state", "ACTION_RECORDED");
        assertThat((String) d1.get("reason")).isEqualTo("event cancelled - no charge");

        voidTicket.voidTicket(new VoidTicketCommand(second, TicketStatus.VOID, "event cancelled - no charge", "admin@example.com"));
        var closed = jdbc.queryForMap("SELECT state, close_reason FROM payment_financial_cases WHERE case_id = ?", caseId);
        assertThat(closed).containsEntry("state", "CLOSED").containsEntry("close_reason", "NON_FINANCIAL_MOCK");
        assertThat(count("SELECT count(*) FROM payment_dispositions WHERE case_id = ? AND action = 'NON_FINANCIAL_CLOSE'", caseId)).isEqualTo(1);

        // no fake refund: payment stays COMPLETED, no refund fields, no REFUNDED ticket, quota not restored by a void
        var pay0 = jdbc.queryForMap("SELECT status, refund_state, refunded_at FROM payment_requests WHERE reservation_id = ?", r.reservationId());
        assertThat(pay0).containsEntry("status", "COMPLETED").containsEntry("refund_state", "NONE");
        assertThat(pay0.get("refunded_at")).isNull();
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'REFUNDED'", r.reservationId())).isZero();
        assertThat(count("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", type.getTicketTypeId())).isEqualTo(issuedBefore);

        // idempotency: a repeated void is refused and appends nothing
        long dispositions = count("SELECT count(*) FROM payment_dispositions WHERE case_id = ?", caseId);
        assertThatThrownBy(() -> voidTicket.voidTicket(new VoidTicketCommand(first, TicketStatus.VOID, "again", "admin@example.com")))
                .isInstanceOf(com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException.class);
        assertThat(count("SELECT count(*) FROM payment_dispositions WHERE case_id = ?", caseId)).isEqualTo(dispositions);
    }

    // ------------------------------------------------------------------------------------------------ void vs check-in (both orders)

    @Test
    void voidCommittedBeforeCheckinRejectsAdmission() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1);
        Ticket t = guestTicket(eventId, type.getTicketTypeId(), "a@example.com");
        String key = globalDevice();
        voidTicket.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "admin void", "admin@example.com"));
        assertThat(scan(key, t.getQrPayload())).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", t.getTicketId())).isZero();
    }

    @Test
    void acceptedAdmissionBlocksManualVoidAndTheAdmissionHistoryIsPreserved() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1);
        Ticket t = guestTicket(eventId, type.getTicketTypeId(), "a@example.com");
        String key = globalDevice();
        assertThat(scan(key, t.getQrPayload())).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThatThrownBy(() -> voidTicket.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "late void", "admin@example.com")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo("ALREADY_USED"));
        assertThat(status(t.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", t.getTicketId())).isEqualTo(1);
    }

    @Test
    void voidRacingCheckinNeverYieldsBothAVoidedTicketAndAnAcceptedAdmission() throws Exception {
        String key = globalDevice();
        int voidWon = 0, scanWon = 0;
        for (int r = 0; r < 15; r++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId, 5, 0, 1, 1);
            Ticket t = guestTicket(eventId, type.getTicketTypeId(), "race" + r + "@example.com");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<Object> fv = pool.submit(() -> { go.await(); try { voidTicket.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "race", "admin@example.com")); return "VOIDED"; } catch (Throwable e) { return codeOf(e); } });
            Future<Object> fs = pool.submit(() -> { go.await(); return scan(key, t.getQrPayload()); });
            go.countDown();
            Object v = fv.get(30, TimeUnit.SECONDS), s = fs.get(30, TimeUnit.SECONDS);
            pool.shutdownNow();
            long accepted = count("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", t.getTicketId());
            if ("VOIDED".equals(v)) { voidWon++; assertThat(accepted).as("round %d void won", r).isZero(); assertThat(s).isEqualTo(CheckinOutcome.TICKET_VOIDED); assertThat(status(t.getTicketId())).isEqualTo("VOID"); }
            else { scanWon++; assertThat(v).as("round %d", r).isEqualTo("ALREADY_USED"); assertThat(accepted).isEqualTo(1); assertThat(status(t.getTicketId())).isEqualTo("ISSUED"); }
        }
        System.out.println("void-vs-checkin voidWon=" + voidWon + " scanWon=" + scanWon);
    }

    // ------------------------------------------------------------------------------------------------ transfer vs event cancellation (both orders) and vs check-in

    @Test
    void cancellationCommittedBeforeTransferRejectsItAndCreatesNoReplacement() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1);
        Ticket t = guestTicket(eventId, type.getTicketTypeId(), "own@example.com");
        cancel(eventId);
        assertThatThrownBy(() -> transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), "own@example.com", "new@example.com", "N")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo("EVENT_CANCELLED"));
        assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ?", eventId)).isEqualTo(1);
        assertThat(status(t.getTicketId())).isEqualTo("ISSUED");
    }

    @Test
    void transferCommittedBeforeCancellationLeavesAProperLineageAndTheReplacementIsRejectedAtTheGate() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1);
        Ticket t = guestTicket(eventId, type.getTicketTypeId(), "own@example.com");
        Ticket n = transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), "own@example.com", "new@example.com", "N"));
        cancel(eventId);
        var row = jdbc.queryForMap("SELECT status, owner_email, root_ticket_id, transferred_from, transfer_count, reservation_id FROM tickets WHERE ticket_id = ?", n.getTicketId());
        assertThat(row).containsEntry("status", "ISSUED").containsEntry("owner_email", "new@example.com").containsEntry("transfer_count", 1);
        assertThat(row.get("root_ticket_id").toString()).isEqualTo(t.getTicketId().toString());
        assertThat(row.get("transferred_from").toString()).isEqualTo(t.getTicketId().toString());
        assertThat(status(t.getTicketId())).isEqualTo("TRANSFERRED");
        assertThat(count("SELECT count(*) FROM tickets WHERE root_ticket_id = ? AND status = 'ISSUED'", t.getTicketId())).isEqualTo(1);
        String key = globalDevice();
        assertThat(scan(key, n.getQrPayload())).as("cancelled-event ticket is not admitted (F6-08)").isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        assertThat(scan(key, t.getQrPayload())).as("old QR of a transferred ticket").isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE event_id = ? AND outcome = 'ACCEPTED'", eventId)).isZero();
    }

    @Test
    void transferRacingCheckinNeverLeavesATransferredTicketWithAnAcceptedAdmission() throws Exception {
        String key = globalDevice();
        for (int r = 0; r < 15; r++) { final int r0 = r;
            UUID eventId = newEvent();
            TicketType type = newType(eventId, 5, 0, 1, 1);
            Ticket t = guestTicket(eventId, type.getTicketTypeId(), "o" + r + "@example.com");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<Object> ft = pool.submit(() -> { go.await(); try { transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), "o" + r0 + "@example.com", "n@example.com", "N")); return "T"; } catch (Throwable e) { return codeOf(e); } });
            Future<Object> fs = pool.submit(() -> { go.await(); return scan(key, t.getQrPayload()); });
            go.countDown();
            ft.get(30, TimeUnit.SECONDS); fs.get(30, TimeUnit.SECONDS);
            pool.shutdownNow();
            assertThat(count("SELECT count(*) FROM tickets x WHERE x.event_id = ? AND x.status = 'TRANSFERRED' AND EXISTS (SELECT 1 FROM checkin_records c WHERE c.ticket_id = x.ticket_id AND c.outcome = 'ACCEPTED')", eventId))
                    .as("round %d", r).isZero();
        }
    }

    // ------------------------------------------------------------------------------------------------ F6-08 gate rejections

    @Test
    void F6_08_theGateRejectsCancelledEventTransferredVoidedProtectedAndInvalidTicketsButKeepsAcceptedHistory() {
        String key = globalDevice();
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 20, 0, 1, 1);
        Ticket ok = guestTicket(eventId, type.getTicketTypeId(), "ok@example.com");
        Ticket toVoid = guestTicket(eventId, type.getTicketTypeId(), "v@example.com");
        Ticket toTransfer = guestTicket(eventId, type.getTicketTypeId(), "t@example.com");
        Ticket protectedT = guestTicket(eventId, type.getTicketTypeId(), "p@example.com");
        assertThat(scan(key, ok.getQrPayload())).isEqualTo(CheckinOutcome.ACCEPTED);
        voidTicket.voidTicket(new VoidTicketCommand(toVoid.getTicketId(), TicketStatus.VOID, "r", "admin@example.com"));
        transfer.transferTicket(new TransferTicketCommand(toTransfer.getTicketId(), "t@example.com", "t2@example.com", "T2"));
        tx.executeWithoutResult(st -> usage.voidTicket(protectedT.getTicketId(), TicketUsagePort.REFUND_HOLD_REASON, Instant.now())); // refund claim hold (financially protected)
        assertThat(scan(key, toVoid.getQrPayload())).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(scan(key, toTransfer.getQrPayload())).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(scan(key, protectedT.getQrPayload())).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(scan(key, ok.getQrPayload().substring(0, ok.getQrPayload().length() - 3) + "AAA")).isEqualTo(CheckinOutcome.INVALID_SIGNATURE);
        // a ticket whose event is cancelled: the authoritative event row (not a cache) decides, even though the ticket row is ISSUED
        UUID cancelledEvent = newEvent();
        TicketType ct = newType(cancelledEvent, 5, 0, 1, 1);
        Ticket c = guestTicket(cancelledEvent, ct.getTicketTypeId(), "c@example.com");
        cancel(cancelledEvent);
        assertThat(status(c.getTicketId())).isEqualTo("ISSUED");
        assertThat(scan(key, c.getQrPayload())).isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        // accepted history preserved
        assertThat(count("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", ok.getTicketId())).isEqualTo(1);
        assertThat(scan(key, ok.getQrPayload())).isEqualTo(CheckinOutcome.DUPLICATE);
    }

    @Test
    void F6_08_cancellationRacingAScanNeverAdmitsAfterTheCancellationCommits() throws Exception {
        String key = globalDevice();
        for (int r = 0; r < 12; r++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId, 5, 0, 1, 1);
            Ticket t = guestTicket(eventId, type.getTicketTypeId(), "k" + r + "@example.com");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<Object> fc = pool.submit(() -> { go.await(); cancel(eventId); return "C"; });
            Future<Object> fs = pool.submit(() -> { go.await(); return scan(key, t.getQrPayload()); });
            go.countDown();
            fc.get(30, TimeUnit.SECONDS); Object s = fs.get(30, TimeUnit.SECONDS);
            pool.shutdownNow();
            assertThat(s).isIn(CheckinOutcome.ACCEPTED, CheckinOutcome.EVENT_CANCELLED);
            // after cancellation committed, any further scan is rejected, whatever happened in the race
            assertThat(scan(key, t.getQrPayload())).isIn(CheckinOutcome.DUPLICATE, CheckinOutcome.EVENT_CANCELLED);
        }
    }

    // ------------------------------------------------------------------------------------------------ D-15 (eight scenarios)

    @Test
    void D15_offlineUsageUncertaintyIsConservative() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 20, 0, 1, 1);
        // 6. online-only: no gate device was ever designated for the event -> usage is establishable (no offline channel exists)
        Ticket t6 = guestTicket(eventId, type.getTicketTypeId(), "s6@example.com");
        assertThat(usage.usageEstablishable(List.of(t6.getTicketId()))).as("scenario 6 online-only").isTrue();
        // 5. a device of ANOTHER event and a global (event-less) device do not affect this event
        UUID other = newEvent();
        eventDevice(other);
        globalDevice();
        assertThat(usage.usageEstablishable(List.of(t6.getTicketId()))).as("scenario 5 unrelated event/global device").isTrue();
        // 1. active designated device with the admission window open
        String key = eventDevice(eventId);
        Ticket t1 = guestTicket(eventId, type.getTicketTypeId(), "s1@example.com");
        assertThat(usage.usageEstablishable(List.of(t1.getTicketId()))).as("scenario 1 active designated device").isFalse();
        // 8. missing synchronisation evidence (device never seen) stays uncertain
        assertThat(jdbc.queryForObject("SELECT count(*) FROM checkin_devices WHERE event_id = ? AND last_seen_at IS NULL", Long.class, eventId)).isEqualTo(1L);
        assertThat(usage.usageEstablishable(List.of(t1.getTicketId()))).as("scenario 8 no sync evidence").isFalse();
        // 4. historical offline authorization (device seen long ago) without proven closure
        jdbc.update("UPDATE checkin_devices SET last_seen_at = now() - interval '30 days' WHERE event_id = ?", eventId);
        assertThat(usage.usageEstablishable(List.of(t1.getTicketId()))).as("scenario 4 historical authorization").isFalse();
        // 2. revoking the device does not prove synchronisation
        jdbc.update("UPDATE checkin_devices SET status = 'REVOKED' WHERE event_id = ?", eventId);
        assertThat(usage.usageEstablishable(List.of(t1.getTicketId()))).as("scenario 2 revoked device").isFalse();
        // 3. the end of the admission window does not prove synchronisation either
        jdbc.update("UPDATE ticket_types SET valid_from = now() - interval '2 days', valid_until = now() - interval '1 day' WHERE ticket_type_id = ?", type.getTicketTypeId());
        assertThat(usage.usageEstablishable(List.of(t1.getTicketId()))).as("scenario 3 expired window").isFalse();
        // 7. an ACCEPTED admission is proof of use; the absence of one is not proof of non-use (checked above)
        UUID eventId2 = newEvent();
        TicketType type2 = newType(eventId2, 5, 0, 1, 1);
        Ticket used = guestTicket(eventId2, type2.getTicketTypeId(), "s7@example.com");
        assertThat(usage.hasAcceptedAdmission(used.getTicketId())).isFalse();
        assertThat(scan(globalDevice(), used.getQrPayload())).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(usage.hasAcceptedAdmission(used.getTicketId())).as("scenario 7 accepted admission").isTrue();
        // consequence for the lifecycle actions: transfer / void refused while uncertain, with a stable code
        assertThatThrownBy(() -> transfer.transferTicket(new TransferTicketCommand(t1.getTicketId(), "s1@example.com", "z@example.com", "Z")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo("USAGE_UNCERTAIN"));
        assertThatThrownBy(() -> voidTicket.voidTicket(new VoidTicketCommand(t1.getTicketId(), TicketStatus.VOID, "x", "admin@example.com")))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo("USAGE_UNCERTAIN"));
        assertThat(key).isNotBlank();
    }

    // ------------------------------------------------------------------------------------------------ non-financial MOCK/FREE/GUEST (F6-09), QR ids, outbox atomicity, cache idempotency

    @Autowired com.ticketing.checkin.infrastructure.messaging.VoidedTicketCacheListener voidedCache;

    @Test
    void TC_ND_02_voidingAFreeTicketCreatesNoFinancialCaseAndTouchesNoMoneyField() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1); // price 0 -> FREE order recognised by the server
        ReservationResult r = reserve.reserveTickets(new ReserveTicketCommand("free@example.com", type.getTicketTypeId(), 1, "F", "free@example.com", null));
        pay.createPaymentRequest(new CreatePaymentRequestCommand("free@example.com", r.reservationId(), null));
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(45)).untilAsserted(() -> assertThat(status(r.tickets().get(0).getTicketId())).isEqualTo("ISSUED"));
        var before = jdbc.queryForMap("SELECT status, provider, amount_cents, refund_state, refunded_at FROM payment_requests WHERE reservation_id = ?", r.reservationId());
        voidTicket.voidTicket(new VoidTicketCommand(r.tickets().get(0).getTicketId(), TicketStatus.VOID, "organizer decision", "admin@example.com"));
        assertThat(status(r.tickets().get(0).getTicketId())).isEqualTo("VOID");
        assertThat(count("SELECT count(*) FROM payment_financial_cases c JOIN payment_requests p USING (payment_request_id) WHERE p.reservation_id = ?", r.reservationId())).isZero();
        assertThat(jdbc.queryForMap("SELECT status, provider, amount_cents, refund_state, refunded_at FROM payment_requests WHERE reservation_id = ?", r.reservationId())).isEqualTo(before);
        assertThat(before).containsEntry("provider", "FREE").containsEntry("refund_state", "NONE");
    }

    @Test
    void TC_ND_03_voidingAGuestTicketTouchesNoMoneyFieldAndNeedsNoPayment() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 100_000, 1, 1);
        Ticket g = guestTicket(eventId, type.getTicketTypeId(), "guest@example.com");
        long paymentsBefore = count("SELECT count(*) FROM payment_requests");
        voidTicket.voidTicket(new VoidTicketCommand(g.getTicketId(), TicketStatus.VOID, "invitation withdrawn", "admin@example.com"));
        assertThat(status(g.getTicketId())).isEqualTo("VOID");
        assertThat(count("SELECT count(*) FROM payment_requests")).isEqualTo(paymentsBefore);
        assertThat(count("SELECT count(*) FROM payment_financial_cases")).isZero();
    }

    @Test
    void TC_QR_03_ticketIdsAreRandomUuidV4AndUnique() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 30, 0, 1, 1);
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        for (int i = 0; i < 20; i++) {
            UUID id = guestTicket(eventId, type.getTicketTypeId(), "q" + i + "@example.com").getTicketId();
            assertThat(id.version()).isEqualTo(4);
            assertThat(ids.add(id)).isTrue();
        }
    }

    @Test
    void TC_CR_01_aTransferAndItsOutboxEventsCommitTogetherSoNothingIsLostIfThePublisherNeverRuns() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0, 1, 1);
        Ticket t = guestTicket(eventId, type.getTicketTypeId(), "crash@example.com");
        Ticket n = transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), "crash@example.com", "next@example.com", "N"));
        // the state change and both events are durable rows from the same commit; publication is a separate, retryable step
        assertThat(count("SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ticket-voided'", t.getTicketId().toString())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ticket-issued'", n.getTicketId().toString())).isEqualTo(1);
        // and a refused transfer leaves no event behind (rolled back with the transaction)
        assertThatThrownBy(() -> transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), "crash@example.com", "other@example.com", "O")))
                .isInstanceOf(TicketNotTransferableException.class);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ticket-voided'", t.getTicketId().toString())).isEqualTo(1);
    }

    @Test
    void TC_TKT_06_S5_aRedeliveredTicketVoidedEventIsIdempotentInTheGateCache() {
        UUID ticketId = UUID.randomUUID();
        var ev = new com.ticketing.checkin.infrastructure.messaging.dto.TicketVoidedEvent(UUID.randomUUID(), ticketId, UUID.randomUUID(), "VOID", "r", Instant.now());
        voidedCache.onTicketVoided(ev);
        voidedCache.onTicketVoided(ev);
        assertThat(count("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", ticketId)).isEqualTo(1);
    }
}
