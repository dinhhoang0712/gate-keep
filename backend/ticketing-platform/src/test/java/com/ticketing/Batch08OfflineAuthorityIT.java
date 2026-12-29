package com.ticketing;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.checkin.application.service.OfflineAuthorityService;
import com.ticketing.checkin.domain.exception.OfflineAuthorityException;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * BATCH-08 Phase 04: offline authority lifecycle on a real PostgreSQL and the production services, plus deterministic two-order tests of
 * designation/snapshot against manual void and ticket transfer (D-B08-18). Ordering is established by observing the advisory-lock wait in
 * pg_locks, never by sleeping.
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
class Batch08OfflineAuthorityIT {

    private static final String ORG = "organizer@example.com";
    private static final int GATE_NAMESPACE = 0x0B03_0001;

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired RegisterDeviceUseCase registerDevice;
    @Autowired VoidTicketUseCase voidTicket;
    @Autowired TransferTicketUseCase transfer;
    @Autowired OfflineAuthorityService authority;
    @Autowired OfflineAuthorityPort port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;

    private final ExecutorService pool = Executors.newCachedThreadPool();

    // ------------------------------------------------------------------ fixtures
    private UUID newEvent() {
        UUID id = createEvent.createEvent(new CreateEventCommand("B08 event " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", id); // fixture only: the lifecycle API is not the subject here
        return id;
    }

    private TicketType newType(UUID eventId, Instant validFrom) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 50_000, 10,
                validFrom, Instant.now().plus(Duration.ofDays(31)), 1, 2));
    }

    private UUID newDevice(UUID eventId) {
        return registerDevice.registerDevice(new RegisterDeviceCommand("gate " + UUID.randomUUID(), eventId, ORG)).device().getDeviceId();
    }

    private UUID paidTicket(TicketType type, String owner) {
        ReservationResult r = reserve.reserveTickets(new ReserveTicketCommand(owner, type.getTicketTypeId(), 1, "Holder", owner, null));
        pay.createPaymentRequest(new CreatePaymentRequestCommand(owner, r.reservationId(), "COMPLETED"));
        UUID ticket = r.tickets().get(0).getTicketId();
        await().atMost(Duration.ofSeconds(60)).until(() -> "ISSUED".equals(status(ticket)));
        return ticket;
    }

    private String status(UUID ticketId) { return jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticketId); }

    private String owner() { return "b08-" + UUID.randomUUID().toString().substring(0, 6) + "@example.com"; }

    /** An ACTIVE-ready (GRANTED) designation for a fresh event. */
    private record Fixture(UUID eventId, UUID deviceId, UUID designationId) { }

    private Fixture granted() {
        UUID eventId = newEvent();
        UUID deviceId = newDevice(eventId);
        return new Fixture(eventId, deviceId, authority.designate(eventId, deviceId, ORG).designationId());
    }

    private boolean gateWaiterExists(UUID eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_locks WHERE locktype = 'advisory' AND classid = ? AND NOT granted)",
                Boolean.class, GATE_NAMESPACE));
    }

    /** Runs {@code holder} inside a transaction, signals once it holds its locks, and keeps the transaction open until {@code release} is counted down. */
    private CompletableFuture<Void> holdOpen(Runnable holder, CountDownLatch holding, CountDownLatch release, boolean rollbackAtEnd) {
        return CompletableFuture.runAsync(() -> new TransactionTemplate(txm).executeWithoutResult(s -> {
            holder.run();
            holding.countDown();
            try {
                if (!release.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("release timeout");
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            if (rollbackAtEnd) s.setRollbackOnly();
        }), pool);
    }

    // ------------------------------------------------------------------ lifecycle and schema invariants
    @Test
    void lifecycle_designate_activate_snapshot_revoke_close_handover() {
        Fixture f = granted();
        var snapshot = authority.activate(f.designationId());
        assertThat(snapshot.version()).isEqualTo(1);
        assertThat(port.find(f.designationId()).orElseThrow().state()).isEqualTo(OfflineAuthorityState.ACTIVE);
        authority.revoke(f.designationId());
        assertThatThrownBy(() -> authority.activate(f.designationId())).isInstanceOf(OfflineAuthorityException.class)
                .extracting("code").isEqualTo(OfflineAuthorityException.FORBIDDEN_TRANSITION);
        assertThatThrownBy(() -> authority.designate(f.eventId(), newDevice(f.eventId()), ORG)).as("revoked but not closed: no handover yet")
                .extracting("code").isEqualTo(OfflineAuthorityException.AUTHORITY_EXISTS);
        assertThatThrownBy(() -> authority.close(f.designationId(), "E1", "", "admin")).extracting("code").isEqualTo(OfflineAuthorityException.EVIDENCE_REQUIRED);
        var closed = authority.close(f.designationId(), "E2", "operator cessation note", "admin");
        assertThat(closed.state()).isEqualTo(OfflineAuthorityState.CLOSED);
        assertThat(closed.resolution()).isEqualTo("CESSATION");
        assertThatThrownBy(() -> authority.revoke(f.designationId())).extracting("code").isEqualTo(OfflineAuthorityException.FORBIDDEN_TRANSITION);
        var next = authority.designate(f.eventId(), newDevice(f.eventId()), ORG);
        assertThat(next.epoch()).as("fencing epoch increases on handover").isEqualTo(2);
    }

    @Test
    void list_pages_newest_first_and_filters_by_event_and_state() {
        Fixture older = granted();
        Fixture newer = granted();
        authority.activate(newer.designationId());
        var forEvent = port.list(older.eventId(), null, 0, 10);
        assertThat(forEvent.totalElements()).isEqualTo(1);
        assertThat(forEvent.content()).extracting("designationId").containsExactly(older.designationId());
        assertThat(port.list(newer.eventId(), OfflineAuthorityState.ACTIVE, 0, 10).totalElements()).isEqualTo(1);
        assertThat(port.list(newer.eventId(), OfflineAuthorityState.GRANTED, 0, 10).totalElements()).isZero();
        var all = port.list(null, null, 0, 2);
        assertThat(all.content()).hasSizeLessThanOrEqualTo(2);
        assertThat(all.totalElements()).isGreaterThanOrEqualTo(2);
        assertThat(all.content()).extracting(OfflineAuthorityPort.Designation::grantedAt).isSortedAccordingTo(java.util.Comparator.<java.time.Instant>reverseOrder());
        assertThat(all.content().get(0).designationId()).isEqualTo(newer.designationId()); // newest granted first
    }

    @Test
    void database_enforces_the_invariants_independently_of_the_service() {
        Fixture f = granted();
        UUID otherDevice = newDevice(f.eventId());
        assertThatThrownBy(() -> jdbc.update("INSERT INTO offline_designations (event_id, device_id, authority_epoch, state, granted_by, granted_at, state_changed_at) VALUES (?, ?, 9, 'GRANTED', 'x', now(), now())",
                f.eventId(), otherDevice)).as("one non-CLOSED designation per event").hasMessageContaining("uq_offline_designation_open_event");
        assertThatThrownBy(() -> jdbc.update("UPDATE offline_designations SET state = 'CLOSED', closed_at = now() WHERE designation_id = ?", f.designationId()))
                .as("CLOSED needs resolution and evidence").hasMessageContaining("chk_offline_designation_resolution");
        assertThatThrownBy(() -> jdbc.update("UPDATE offline_designations SET resolution = 'RECONCILED' WHERE designation_id = ?", f.designationId()))
                .as("a non-CLOSED designation is UNRESOLVED").hasMessageContaining("chk_offline_designation_resolution");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO offline_designations (event_id, device_id, authority_epoch, state, granted_by, granted_at, state_changed_at) VALUES (?, ?, 1, 'CLOSED', 'x', now(), now())",
                UUID.randomUUID(), UUID.randomUUID())).as("device foreign key").hasMessageContaining("violates");
    }

    @Test
    void designation_fails_closed_when_the_gate_mode_is_off_and_creates_nothing() {
        UUID eventId = newEvent();
        UUID deviceId = newDevice(eventId);
        Object adapter = AopProxyUtils.getSingletonTarget(port) != null ? AopProxyUtils.getSingletonTarget(port) : port;
        ReflectionTestUtils.setField(adapter, "gateMode", "off");
        try {
            assertThatThrownBy(() -> authority.designate(eventId, deviceId, ORG)).extracting("code").isEqualTo(OfflineAuthorityException.GATE_DISABLED);
        } finally {
            ReflectionTestUtils.setField(adapter, "gateMode", "shared");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM offline_designations WHERE event_id = ?", Long.class, eventId)).isZero();
    }

    @Test
    void gate_off_also_refuses_activation_and_snapshot_refresh() {
        Fixture f = granted();
        Object adapter = AopProxyUtils.getSingletonTarget(port) != null ? AopProxyUtils.getSingletonTarget(port) : port;
        ReflectionTestUtils.setField(adapter, "gateMode", "off");
        try {
            assertThatThrownBy(() -> authority.activate(f.designationId())).extracting("code").isEqualTo(OfflineAuthorityException.GATE_DISABLED);
        } finally {
            ReflectionTestUtils.setField(adapter, "gateMode", "shared");
        }
        assertThat(port.find(f.designationId()).orElseThrow().state()).isEqualTo(OfflineAuthorityState.GRANTED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM offline_snapshots WHERE designation_id = ?", Long.class, f.designationId())).isZero();
    }

    // ------------------------------------------------------------------ deterministic two-order tests with the production services
    /** C (manual void) first: the void holds the gate SHARED; activation waits, then its snapshot contains the voided ticket. */
    @Test
    void voidFirst_activationWaitsAndTheSnapshotContainsTheHeldTicket() throws Exception {
        Fixture f = granted();
        TicketType type = newType(f.eventId(), Instant.now().minusSeconds(3600));
        UUID ticket = paidTicket(type, owner());
        // the hold is the void itself; D-15 does not block here because the void happens before any scan, with a device already registered and the window open:
        // usageEstablishable is false for an opened window + device, so the void is refused. Use a ticket whose window is still closed instead (next test); here the
        // held ticket comes from a transfer-free path: a MANUAL void on a not-yet-valid ticket type.
        TicketType future = newType(f.eventId(), Instant.now().plus(Duration.ofDays(5)));
        UUID futureTicket = paidTicket(future, owner());
        CountDownLatch holding = new CountDownLatch(1), release = new CountDownLatch(1);
        var voiding = holdOpen(() -> voidTicket.voidTicket(new VoidTicketCommand(futureTicket, TicketStatus.VOID, "b08 order test", "admin@example.com")), holding, release, false);
        assertThat(holding.await(60, TimeUnit.SECONDS)).isTrue();
        var activating = CompletableFuture.supplyAsync(() -> authority.activate(f.designationId()), pool);
        await().atMost(Duration.ofSeconds(30)).until(() -> gateWaiterExists(f.eventId()));
        assertThat(activating.isDone()).as("activation must wait for the in-flight void").isFalse();
        release.countDown();
        voiding.get(30, TimeUnit.SECONDS);
        var snapshot = activating.get(30, TimeUnit.SECONDS);
        assertThat(snapshot.deniedTicketIds()).contains(futureTicket).doesNotContain(ticket);
        assertThat(status(futureTicket)).isEqualTo("VOID");
    }

    /** D first: activation holds the gate EXCLUSIVE; the void waits, completes afterwards, and a refreshed snapshot (version 2) then contains it. */
    @Test
    void activationFirst_voidWaitsThenARefreshedSnapshotContainsTheTicket() throws Exception {
        Fixture f = granted();
        TicketType future = newType(f.eventId(), Instant.now().plus(Duration.ofDays(5)));
        UUID ticket = paidTicket(future, owner());
        CountDownLatch holding = new CountDownLatch(1), release = new CountDownLatch(1);
        var activating = holdOpen(() -> authority.activate(f.designationId()), holding, release, false);
        assertThat(holding.await(60, TimeUnit.SECONDS)).isTrue();
        var voiding = CompletableFuture.runAsync(() -> voidTicket.voidTicket(new VoidTicketCommand(ticket, TicketStatus.VOID, "b08 order test", "admin@example.com")), pool);
        await().atMost(Duration.ofSeconds(30)).until(() -> gateWaiterExists(f.eventId()));
        assertThat(voiding.isDone()).as("the void must wait for the activation transaction").isFalse();
        assertThat(status(ticket)).isEqualTo("ISSUED");
        release.countDown();
        activating.get(30, TimeUnit.SECONDS);
        voiding.get(30, TimeUnit.SECONDS);
        assertThat(port.latestSnapshot(f.designationId()).orElseThrow().deniedTicketIds()).as("v1 was cut before the void committed").doesNotContain(ticket);
        var refreshed = authority.refreshSnapshot(f.designationId());
        assertThat(refreshed.version()).isEqualTo(2);
        assertThat(refreshed.deniedTicketIds()).contains(ticket);
    }

    /** D-15 closure after activation: a ticket whose window is open cannot be voided or transferred once a device exists for the event. */
    @Test
    void afterTheDeviceExistsAnOpenWindowTicketCannotBeVoidedOrTransferred() {
        Fixture f = granted();
        authority.activate(f.designationId());
        TicketType open = newType(f.eventId(), Instant.now().minusSeconds(3600));
        String owner = owner();
        UUID ticket = paidTicket(open, owner);
        assertThatThrownBy(() -> voidTicket.voidTicket(new VoidTicketCommand(ticket, TicketStatus.VOID, "x", "admin@example.com"))).hasMessageContaining("cannot be voided now");
        assertThatThrownBy(() -> transfer.transferTicket(new TransferTicketCommand(ticket, owner, owner() , "N"))).isNotNull();
        assertThat(status(ticket)).isEqualTo("ISSUED");
    }

    /** Transfer vs activation, both orders. */
    @Test
    void transferFirst_activationWaits_and_activationFirst_transferWaits() throws Exception {
        for (boolean transferFirst : new boolean[]{true, false}) {
            Fixture f = granted();
            TicketType future = newType(f.eventId(), Instant.now().plus(Duration.ofDays(5)));
            String owner = owner();
            UUID ticket = paidTicket(future, owner);
            String to = owner();
            CountDownLatch holding = new CountDownLatch(1), release = new CountDownLatch(1);
            CompletableFuture<?> first, second;
            if (transferFirst) {
                first = holdOpen(() -> transfer.transferTicket(new TransferTicketCommand(ticket, owner, to, "N")), holding, release, false);
                assertThat(holding.await(60, TimeUnit.SECONDS)).isTrue();
                second = CompletableFuture.supplyAsync(() -> authority.activate(f.designationId()), pool);
            } else {
                first = holdOpen(() -> authority.activate(f.designationId()), holding, release, false);
                assertThat(holding.await(60, TimeUnit.SECONDS)).isTrue();
                second = CompletableFuture.runAsync(() -> transfer.transferTicket(new TransferTicketCommand(ticket, owner, to, "N")), pool);
            }
            await().atMost(Duration.ofSeconds(30)).until(() -> gateWaiterExists(f.eventId()));
            assertThat(second.isDone()).as("transferFirst=%s: the second side must wait", transferFirst).isFalse();
            release.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
            var snap = port.latestSnapshot(f.designationId()).orElseThrow();
            if (transferFirst) assertThat(snap.deniedTicketIds()).as("old ticket TRANSFERRED before the cut").contains(ticket);
            else assertThat(snap.deniedTicketIds()).doesNotContain(ticket);
        }
    }

    /** Rollback of the in-flight side releases the gate and leaves no residue in the other side's outcome. */
    @Test
    void rollbackOfTheVoidLeavesTheSnapshotWithoutTheTicketAndTheTicketIssued() throws Exception {
        Fixture f = granted();
        TicketType future = newType(f.eventId(), Instant.now().plus(Duration.ofDays(5)));
        UUID ticket = paidTicket(future, owner());
        CountDownLatch holding = new CountDownLatch(1), release = new CountDownLatch(1);
        var voiding = holdOpen(() -> voidTicket.voidTicket(new VoidTicketCommand(ticket, TicketStatus.VOID, "b08 rollback", "admin@example.com")), holding, release, true);
        assertThat(holding.await(60, TimeUnit.SECONDS)).isTrue();
        var activating = CompletableFuture.supplyAsync(() -> authority.activate(f.designationId()), pool);
        await().atMost(Duration.ofSeconds(30)).until(() -> gateWaiterExists(f.eventId()));
        release.countDown();
        voiding.get(30, TimeUnit.SECONDS);
        assertThat(activating.get(30, TimeUnit.SECONDS).deniedTicketIds()).doesNotContain(ticket);
        assertThat(status(ticket)).isEqualTo("ISSUED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", Long.class, ticket)).isZero();
    }
}
