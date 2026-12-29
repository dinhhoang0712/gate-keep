package com.ticketing;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.model.Event;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TC-CONC-01 / TC-CONC-08: changing event dates versus ticket issuance (reservation / guest invitation) on real PostgreSQL 16.
 * Deterministic orderings first, then repeated races asserting the invariant that the outcome is always one of the two legal
 * serial orders and that no deadlock or hang occurs.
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
class CanonicalConcurrencyIT {

    static final String ORG = "organizer@example.com";

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createType;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired InviteGuestsUseCase invite;
    @Autowired EventRepositoryPort events;
    @Autowired JdbcTemplate db;

    Event newEvent() {
        return createEvent.createEvent(new CreateEventCommand("CONC " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.SECONDS), Instant.now().plus(Duration.ofDays(31)).truncatedTo(ChronoUnit.SECONDS),
                ORG, "d", null, null));
    }

    TicketType newType(UUID eventId, int quota) {
        return createType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 1000, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
    }

    void reserveOne(UUID typeId, String who) {
        reserve.reserveTickets(new ReserveTicketCommand(who, typeId, 1, "Holder", who, null));
    }

    void inviteOne(UUID eventId, UUID typeId, String email) {
        invite.inviteGuests(new InviteGuestsCommand(eventId, typeId, List.of(new Guest("G", email)), ORG));
    }

    void shiftDates(Event e, Duration by) {
        updateEvent.updateEvent(new UpdateEventCommand(e.getEventId(), null, null, null, null,
                e.getStartsAt().plus(by), e.getEndsAt().plus(by), null));
    }

    long tickets(UUID eventId) {
        return db.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ?", Long.class, eventId);
    }

    @Test
    void TC_CONC_01_dateChangeVersusReservationFollowsOneOfTheTwoSerialOrders() throws Exception {
        // reserve first -> the date change is refused and the dates are untouched
        Event a = newEvent();
        TicketType ta = newType(a.getEventId(), 5);
        reserveOne(ta.getTicketTypeId(), "first@example.com");
        assertThatThrownBy(() -> shiftDates(a, Duration.ofHours(1))).isInstanceOf(InvalidEventChangeException.class);
        assertThat(events.findByEventId(a.getEventId()).orElseThrow().getStartsAt()).isEqualTo(a.getStartsAt());

        // date change first -> the later reservation sees the new dates (event moved into the past = not open)
        Event b = newEvent();
        TicketType tb = newType(b.getEventId(), 5);
        updateEvent.updateEvent(new UpdateEventCommand(b.getEventId(), null, null, null, null,
                Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS), Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS), null));
        assertThatThrownBy(() -> reserveOne(tb.getTicketTypeId(), "late@example.com")).isInstanceOf(EventNotOpenException.class);
        assertThat(tickets(b.getEventId())).isZero();

        // races: always exactly one legal outcome, never a hang or deadlock
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 25; round++) {
                Event e = newEvent();
                TicketType t = newType(e.getEventId(), 5);
                CountDownLatch go = new CountDownLatch(1);
                Future<Boolean> reserved = pool.submit(() -> { go.await(); reserveOne(t.getTicketTypeId(), "r" + System.nanoTime() + "@example.com"); return true; });
                Future<Boolean> shifted = pool.submit(() -> {
                    go.await();
                    try { shiftDates(e, Duration.ofHours(2)); return true; } catch (InvalidEventChangeException conflict) { return false; }
                });
                go.countDown();
                assertThat(reserved.get(30, TimeUnit.SECONDS)).as("round " + round + " reserve").isTrue();
                boolean dateChanged = shifted.get(30, TimeUnit.SECONDS);
                Event after = events.findByEventId(e.getEventId()).orElseThrow();
                assertThat(after.getStartsAt()).as("round " + round).isEqualTo(dateChanged ? e.getStartsAt().plus(Duration.ofHours(2)) : e.getStartsAt());
                assertThat(tickets(e.getEventId())).isEqualTo(1);
                // once a ticket exists the dates are locked, whichever won the race
                assertThatThrownBy(() -> shiftDates(after, Duration.ofHours(3))).isInstanceOf(InvalidEventChangeException.class);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void TC_CONC_08_dateChangeVersusGuestInvitationFollowsOneOfTheTwoSerialOrders() throws Exception {
        Event a = newEvent();
        TicketType ta = newType(a.getEventId(), 5);
        inviteOne(a.getEventId(), ta.getTicketTypeId(), "g1@example.com");
        assertThatThrownBy(() -> shiftDates(a, Duration.ofHours(1))).isInstanceOf(InvalidEventChangeException.class);
        assertThat(events.findByEventId(a.getEventId()).orElseThrow().getEndsAt()).isEqualTo(a.getEndsAt());

        Event b = newEvent();
        TicketType tb = newType(b.getEventId(), 5);
        updateEvent.updateEvent(new UpdateEventCommand(b.getEventId(), null, null, null, null,
                Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS), Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS), null));
        assertThatThrownBy(() -> inviteOne(b.getEventId(), tb.getTicketTypeId(), "g2@example.com")).isInstanceOf(EventNotOpenException.class);
        assertThat(tickets(b.getEventId())).isZero();

        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 25; round++) {
                Event e = newEvent();
                TicketType t = newType(e.getEventId(), 5);
                CountDownLatch go = new CountDownLatch(1);
                Future<Boolean> invited = pool.submit(() -> { go.await(); inviteOne(e.getEventId(), t.getTicketTypeId(), "g" + System.nanoTime() + "@example.com"); return true; });
                Future<Boolean> shifted = pool.submit(() -> {
                    go.await();
                    try { shiftDates(e, Duration.ofHours(2)); return true; } catch (InvalidEventChangeException conflict) { return false; }
                });
                go.countDown();
                try {
                    assertThat(invited.get(30, TimeUnit.SECONDS)).as("round " + round + " invite").isTrue();
                } catch (ExecutionException notOpen) {
                    throw new AssertionError("guest invitation failed in round " + round, notOpen.getCause());
                }
                boolean dateChanged = shifted.get(30, TimeUnit.SECONDS);
                Event after = events.findByEventId(e.getEventId()).orElseThrow();
                assertThat(after.getStartsAt()).as("round " + round).isEqualTo(dateChanged ? e.getStartsAt().plus(Duration.ofHours(2)) : e.getStartsAt());
                assertThat(tickets(e.getEventId())).isEqualTo(1);
                assertThatThrownBy(() -> shiftDates(after, Duration.ofHours(3))).isInstanceOf(InvalidEventChangeException.class);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
