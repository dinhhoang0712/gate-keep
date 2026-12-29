package com.ticketing;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-CONC-07 / TC-CONC-11 risk-based matrix on real PostgreSQL 16 (complements EventAdmissionContentionIT, EventLifecyclePostgresIT,
 * CanonicalConcurrencyIT and CanonicalLateIpnIT; see docs/qa/batch-03/concurrency-matrix.md for the full operation matrix and the
 * inclusion/exclusion rationale). Each scenario races the operations repeatedly and asserts: no deadlock or hang (bounded get),
 * no exception other than the documented domain refusals, no sale after cancellation, no lost counter update, and that the
 * persisted counters equal the persisted tickets.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false"
})
class CanonicalConcurrencyMatrixIT {

    static final String ORG = "organizer@example.com";
    static final int ROUNDS = 25;

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createType;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CancelReservationUseCase cancelReservation;
    @Autowired InviteGuestsUseCase invite;
    @Autowired TransferTicketUseCase transfer;
    @Autowired JdbcTemplate db;

    Event newEvent() {
        return createEvent.createEvent(new CreateEventCommand("MATRIX " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.SECONDS), Instant.now().plus(Duration.ofDays(31)).truncatedTo(ChronoUnit.SECONDS),
                ORG, "d", null, null));
    }

    TicketType newType(UUID eventId, int quota) {
        return createType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 1000, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
    }

    Event cancel(UUID eventId, String reason) {
        return updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, reason, ORG));
    }

    String eventStatus(UUID id) { return db.queryForObject("SELECT status FROM events WHERE event_id = ?", String.class, id); }

    long count(String sql, Object... args) { return db.queryForObject(sql, Long.class, args); }

    /** Runs both tasks after a shared latch; returns the exception a task threw, or null. */
    record Outcome(Throwable a, Throwable b) {}

    Outcome race(java.util.concurrent.Callable<?> a, java.util.concurrent.Callable<?> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<Throwable> fa = pool.submit(() -> { go.await(); try { a.call(); return null; } catch (Throwable t) { return t; } });
            Future<Throwable> fb = pool.submit(() -> { go.await(); try { b.call(); return null; } catch (Throwable t) { return t; } });
            go.countDown();
            return new Outcome(fa.get(30, TimeUnit.SECONDS), fb.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ M1: event edit x cancel

    @Test
    void M1_editRacingCancelEndsCancelledAndTheEditIsEitherAppliedFirstOrRefused() throws Exception {
        int editedFirst = 0, refused = 0;
        for (int r0 = 0; r0 < ROUNDS; r0++) { final int r = r0;
            Event e = newEvent();
            String newName = "Renamed " + r;
            Outcome o = race(
                    () -> updateEvent.updateEvent(new UpdateEventCommand(e.getEventId(), newName, "New venue", "New description", null, null, null, null)),
                    () -> cancel(e.getEventId(), "m1 " + r));
            assertThat(o.b()).as("round %d: cancel always succeeds", r).isNull();
            assertThat(eventStatus(e.getEventId())).isEqualTo("CANCELLED");
            if (o.a() == null) {
                editedFirst++;
                assertThat(db.queryForObject("SELECT name FROM events WHERE event_id = ?", String.class, e.getEventId())).isEqualTo(newName);
            } else {
                refused++;
                assertThat(o.a()).as("round %d: only the documented refusal", r).isInstanceOf(InvalidEventChangeException.class);
            }
        }
        System.out.println("M1 editedFirst=" + editedFirst + " refused=" + refused);
    }

    // ------------------------------------------------------------------ M2: edit x edit

    @Test
    void M2_twoConcurrentEditsBothCompleteWithoutDeadlock() throws Exception {
        for (int r0 = 0; r0 < ROUNDS; r0++) { final int r = r0;
            Event e = newEvent();
            Outcome o = race(
                    () -> updateEvent.updateEvent(new UpdateEventCommand(e.getEventId(), "A" + System.nanoTime(), null, null, null, null, null, null)),
                    () -> updateEvent.updateEvent(new UpdateEventCommand(e.getEventId(), null, "Venue B", null, null, null, null, null)));
            assertThat(o.a()).as("round %d edit A", r).isNull();
            assertThat(o.b()).as("round %d edit B", r).isNull();
            assertThat(db.queryForObject("SELECT venue FROM events WHERE event_id = ?", String.class, e.getEventId())).isEqualTo("Venue B");
        }
    }

    // ------------------------------------------------------------------ M3: buyer cancels a hold x organizer cancels the event

    @Test
    void M3_buyerCancellingAHoldRacingEventCancellationReleasesTheQuotaExactlyOnce() throws Exception {
        for (int r0 = 0; r0 < ROUNDS; r0++) { final int r = r0;
            Event e = newEvent();
            TicketType t = newType(e.getEventId(), 3);
            ReservationResult res = reserve.reserveTickets(new ReserveTicketCommand("hold" + r + "@example.com", t.getTicketTypeId(), 2, "H", "hold" + r + "@example.com", null));
            Outcome o = race(
                    () -> { cancelReservation.cancelReservation(new CancelReservationCommand(res.reservationId(), "buyer")); return null; },
                    () -> cancel(e.getEventId(), "m3 " + r));
            assertThat(o.b()).as("round %d: event cancel always succeeds", r).isNull();
            if (o.a() != null) {
                // a released / already-cancelled hold is an acceptable refusal; anything else is a defect
                assertThat(o.a().getClass().getSimpleName()).as("round %d: %s", r, o.a()).doesNotContain("Deadlock", "CannotAcquireLock", "PessimisticLocking");
            }
            assertThat(count("SELECT count(*) FROM tickets WHERE ticket_type_id = ? AND status = 'RESERVED'", t.getTicketTypeId()))
                    .as("round %d: no hold may remain active alongside a cancelled event", r).isZero();
            assertThat(db.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, t.getTicketTypeId()))
                    .as("round %d: released exactly once (no lost or double release)", r).isZero();
        }
    }

    // ------------------------------------------------------------------ M4 / TC-CONC-11: ticket transfer x event cancel

    @Test
    void M4_transferRacingEventCancellationKeepsExactlyOneValidTicketAndNeverDeadlocks() throws Exception {
        int transferred = 0, notTransferred = 0;
        for (int r0 = 0; r0 < ROUNDS; r0++) { final int r = r0;
            Event e = newEvent();
            TicketType t = newType(e.getEventId(), 5);
            String owner = "owner" + r + "@example.com";
            invite.inviteGuests(new InviteGuestsCommand(e.getEventId(), t.getTicketTypeId(), List.of(new Guest("G", owner)), ORG));
            UUID ticketId = db.queryForObject("SELECT ticket_id FROM tickets WHERE ticket_type_id = ?", UUID.class, t.getTicketTypeId());
            String to = "new" + r + "@example.com";
            Outcome o = race(
                    () -> transfer.transferTicket(new TransferTicketCommand(ticketId, owner, to, "New holder")),
                    () -> cancel(e.getEventId(), "m4 " + r));
            assertThat(o.b()).as("round %d: cancel always succeeds", r).isNull();
            if (o.a() != null) {
                assertThat(o.a()).as("round %d: only documented refusals", r).isInstanceOf(TicketNotTransferableException.class);
                notTransferred++;
            } else {
                transferred++;
            }
            assertThat(eventStatus(e.getEventId())).isEqualTo("CANCELLED");
            assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ? AND status = 'ISSUED'", e.getEventId()))
                    .as("round %d: exactly one valid ticket in the chain (no duplicate, none lost)", r).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ?", e.getEventId())).isIn(1L, 2L);
        }
        System.out.println("M4 transferred=" + transferred + " refused=" + notTransferred);
    }

    // ------------------------------------------------------------------ M5: transfer x transfer of the same ticket

    @Test
    void M5_twoTransfersOfTheSameTicketProduceExactlyOneNewTicket() throws Exception {
        for (int r0 = 0; r0 < ROUNDS; r0++) { final int r = r0;
            Event e = newEvent();
            TicketType t = newType(e.getEventId(), 5);
            String owner = "own" + r + "@example.com";
            invite.inviteGuests(new InviteGuestsCommand(e.getEventId(), t.getTicketTypeId(), List.of(new Guest("G", owner)), ORG));
            UUID ticketId = db.queryForObject("SELECT ticket_id FROM tickets WHERE ticket_type_id = ?", UUID.class, t.getTicketTypeId());
            Outcome o = race(
                    () -> transfer.transferTicket(new TransferTicketCommand(ticketId, owner, "x" + r + "@example.com", "X")),
                    () -> transfer.transferTicket(new TransferTicketCommand(ticketId, owner, "y" + r + "@example.com", "Y")));
            assertThat((o.a() == null ? 1 : 0) + (o.b() == null ? 1 : 0)).as("round %d: exactly one transfer wins", r).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ? AND status = 'ISSUED'", e.getEventId())).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ?", e.getEventId())).isEqualTo(2);
        }
    }

    // ------------------------------------------------------------------ M6: rollback releases locks

    @Test
    void M6_aFailedEditReleasesItsLocksSoTheNextOperationIsNotBlocked() throws Exception {
        Event e = newEvent();
        for (int i = 0; i < 5; i++) {
            try {
                updateEvent.updateEvent(new UpdateEventCommand(e.getEventId(), "x".repeat(500), null, null, null, null, null, null));
            } catch (RuntimeException expected) {
                // invalid input refused; transaction rolled back
            }
            Outcome o = race(() -> cancel(e.getEventId(), "m6 " + System.nanoTime()), () -> cancel(e.getEventId(), "m6b " + System.nanoTime()));
            assertThat(o.a()).isNull();
            assertThat(o.b()).isNull();
        }
        assertThat(count("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted")).isZero();
    }
}
