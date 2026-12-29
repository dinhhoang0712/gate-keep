package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.service.ReservationExpiryService.Result;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationExpiryServiceTest {

    private static final Instant EXPIRES = Instant.parse("2026-12-11T10:00:00Z");

    @Mock TicketRepositoryPort tickets;
    @Mock EventRepositoryPort events;
    @Mock CancelReservationUseCase cancel;
    @Mock ReservationPaymentGuardPort guard;
    @Mock ReservationLockPort locks;

    private final UUID reservationId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    private ReservationExpiryService at(Instant now) {
        return new ReservationExpiryService(tickets, events, cancel, guard, locks, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void held(EventStatus eventStatus) {
        when(tickets.findEventIdByReservationId(reservationId)).thenReturn(Optional.of(eventId));
        when(events.lockShared(eventId)).thenReturn(Optional.of(Event.builder().eventId(eventId).status(eventStatus).build()));
        when(tickets.findByReservationId(reservationId)).thenReturn(List.of(
                Ticket.builder().status(TicketStatus.RESERVED).reservationId(reservationId).reservationExpiresAt(EXPIRES).build()));
    }

    @Test
    void theBoundaryIsExclusive_expiredExactlyAtExpiresAt_notOneMillisecondBefore() {
        held(EventStatus.PUBLISHED);
        when(cancel.cancelReservation(any())).thenReturn(CancelOutcome.CANCELLED);

        assertThat(at(EXPIRES.minusMillis(1)).releaseIfEligible(reservationId)).isEqualTo(Result.SKIPPED_NOT_ELIGIBLE);
        verify(cancel, never()).cancelReservation(any());

        assertThat(at(EXPIRES).releaseIfEligible(reservationId)).isEqualTo(Result.RELEASED); // now >= expiresAt
        verify(cancel).cancelReservation(new CancelReservationCommand(reservationId, "reservation expired"));
    }

    @Test
    void locksEventBeforeTheReservationAndBoundsTheLockWait() {
        held(EventStatus.PUBLISHED);
        when(cancel.cancelReservation(any())).thenReturn(CancelOutcome.CANCELLED);
        at(EXPIRES.plusSeconds(1)).releaseIfEligible(reservationId);

        InOrder order = inOrder(locks, events, tickets);
        order.verify(locks).applyLockTimeout();
        order.verify(events).lockShared(eventId);
        order.verify(tickets).lockReservation(reservationId);
    }

    @Test
    void aCancelledEventsUnprotectedHoldIsReleasedBeforeItsTtl() {
        held(EventStatus.CANCELLED);
        when(cancel.cancelReservation(any())).thenReturn(CancelOutcome.CANCELLED);
        assertThat(at(EXPIRES.minusSeconds(300)).releaseIfEligible(reservationId)).isEqualTo(Result.RELEASED);
        verify(cancel).cancelReservation(new CancelReservationCommand(reservationId, "event cancelled"));
    }

    @Test
    void aProtectedHoldIsReportedAsSkippedNeverReleased() {
        held(EventStatus.PUBLISHED);
        when(cancel.cancelReservation(any())).thenReturn(CancelOutcome.PROTECTED);
        assertThat(at(EXPIRES.plusSeconds(5)).releaseIfEligible(reservationId)).isEqualTo(Result.SKIPPED_PROTECTED);
    }

    @Test
    void aReservationWithNothingHeldAnymoreIsASafeNoOp() {
        when(tickets.findEventIdByReservationId(reservationId)).thenReturn(Optional.of(eventId));
        when(events.lockShared(eventId)).thenReturn(Optional.of(Event.builder().eventId(eventId).status(EventStatus.PUBLISHED).build()));
        when(tickets.findByReservationId(reservationId)).thenReturn(List.of(Ticket.builder().status(TicketStatus.CANCELLED).build()));
        assertThat(at(EXPIRES.plusSeconds(5)).releaseIfEligible(reservationId)).isEqualTo(Result.SKIPPED_NOTHING_HELD);
        verify(cancel, never()).cancelReservation(any());
    }
}
