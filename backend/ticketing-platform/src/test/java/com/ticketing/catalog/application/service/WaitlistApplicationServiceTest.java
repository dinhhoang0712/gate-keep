package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistUseCase.JoinWaitlistCommand;
import com.ticketing.catalog.domain.exception.WaitlistEntryNotFoundException;
import com.ticketing.catalog.domain.exception.WaitlistException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.domain.model.WaitlistEntry;
import com.ticketing.catalog.domain.model.WaitlistStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WaitlistApplicationServiceTest {

    @Mock private WaitlistRepositoryPort waitlist;
    @Mock private TicketTypeRepositoryPort types;
    @Mock private EventRepositoryPort events;
    @Mock private CancelReservationUseCase cancelReservation;

    private WaitlistApplicationService service;
    private final UUID eventId = UUID.randomUUID();
    private final UUID typeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new WaitlistApplicationService(waitlist, types, events, cancelReservation, new com.ticketing.support.RecordingAuditPort());
        ReflectionTestUtils.setField(service, "maxActivePerAccount", 5);
        ReflectionTestUtils.setField(service, "maxTicketsPerEntry", 10);
    }

    private void soldOutType(int quota, int issued, int reserved) {
        when(types.findPreviewByTicketTypeId(typeId)).thenReturn(Optional.of(new com.ticketing.catalog.application.port.TicketTypeRepositoryPort.TicketTypePreview(eventId, 1)));
        when(types.findByTicketTypeIdForUpdate(typeId)).thenReturn(Optional.of(TicketType.builder().ticketTypeId(typeId).eventId(eventId)
                .quota(quota).issuedCount(issued).reservedCount(reserved).bundleSize(1).build()));
        when(events.lockShared(eventId)).thenReturn(Optional.of(Event.builder().eventId(eventId).status(EventStatus.PUBLISHED)
                .startsAt(Instant.now().plusSeconds(3600)).endsAt(Instant.now().plusSeconds(7200)).build()));
    }

    private JoinWaitlistCommand join(int qty) {
        return new JoinWaitlistCommand("Buyer@X.com", typeId, qty, "B", "Buyer@X.com");
    }

    @Test
    void joinsAWaitingListOnlyWhenTheRequestedQuantityIsNotAvailable() {
        soldOutType(10, 9, 1);
        when(waitlist.sumWaitingQuantity(typeId)).thenReturn(0L);
        when(waitlist.findActive(typeId, "buyer@x.com")).thenReturn(Optional.empty());
        when(waitlist.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));

        WaitlistEntry entry = service.join(join(2));

        assertThat(entry.getStatus()).isEqualTo(WaitlistStatus.WAITING);
        assertThat(entry.getOwnerEmail()).isEqualTo("buyer@x.com");
        assertThat(entry.getQuantity()).isEqualTo(2);
    }

    /** TC-WLT-01-03 (BATCH-09 DEF-WLT-01): quantity x bundleSize above the per-account hold cap is a 400, never a queue place nobody can serve. */
    @Test
    void anEntryWhosePhysicalTicketsExceedTheHoldCapIsRejectedBeforeAnythingIsWritten() {
        when(types.findPreviewByTicketTypeId(typeId)).thenReturn(Optional.of(new com.ticketing.catalog.application.port.TicketTypeRepositoryPort.TicketTypePreview(eventId, 4)));
        when(types.findByTicketTypeIdForUpdate(typeId)).thenReturn(Optional.of(TicketType.builder().ticketTypeId(typeId).eventId(eventId)
                .quota(40).issuedCount(40).reservedCount(0).bundleSize(4).build()));
        when(events.lockShared(eventId)).thenReturn(Optional.of(Event.builder().eventId(eventId).status(EventStatus.PUBLISHED)
                .startsAt(Instant.now().plusSeconds(3600)).endsAt(Instant.now().plusSeconds(7200)).build()));
        assertThatThrownBy(() -> service.join(join(3))) // 3 x 4 = 12 > 10
                .isInstanceOf(com.ticketing.catalog.domain.exception.InvalidEventInputException.class);
        verify(waitlist, never()).save(any());
    }

    @Test
    void anEntryExactlyAtTheHoldCapIsAccepted() {
        when(types.findPreviewByTicketTypeId(typeId)).thenReturn(Optional.of(new com.ticketing.catalog.application.port.TicketTypeRepositoryPort.TicketTypePreview(eventId, 5)));
        when(types.findByTicketTypeIdForUpdate(typeId)).thenReturn(Optional.of(TicketType.builder().ticketTypeId(typeId).eventId(eventId)
                .quota(40).issuedCount(40).reservedCount(0).bundleSize(5).build()));
        when(events.lockShared(eventId)).thenReturn(Optional.of(Event.builder().eventId(eventId).status(EventStatus.PUBLISHED)
                .startsAt(Instant.now().plusSeconds(3600)).endsAt(Instant.now().plusSeconds(7200)).build()));
        when(waitlist.sumWaitingQuantity(typeId)).thenReturn(0L);
        when(waitlist.findActive(typeId, "buyer@x.com")).thenReturn(Optional.empty());
        when(waitlist.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        assertThat(service.join(join(2)).getStatus()).isEqualTo(WaitlistStatus.WAITING); // 2 x 5 = 10
    }

    @Test
    void refusesWhenTicketsAreAvailableRightNow() {
        soldOutType(10, 5, 0);
        when(waitlist.sumWaitingQuantity(typeId)).thenReturn(0L);
        assertThatThrownBy(() -> service.join(join(2))).isInstanceOf(WaitlistException.class).hasMessageContaining("available");
        verify(waitlist, never()).save(any());
    }

    @Test
    void quotaAlreadySpokenForByPeopleAheadDoesNotCountAsAvailable() {
        soldOutType(10, 6, 0); // 4 free but 4 units are already waiting for them
        when(waitlist.sumWaitingQuantity(typeId)).thenReturn(4L);
        when(waitlist.findActive(typeId, "buyer@x.com")).thenReturn(Optional.empty());
        when(waitlist.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        assertThat(service.join(join(1)).getStatus()).isEqualTo(WaitlistStatus.WAITING);
    }

    @Test
    void oneLivePlaceInLinePerTicketTypeAndACapPerAccount() {
        soldOutType(10, 10, 0);
        when(waitlist.sumWaitingQuantity(typeId)).thenReturn(0L);
        when(waitlist.findActive(typeId, "buyer@x.com")).thenReturn(Optional.of(WaitlistEntry.builder().build()));
        assertThatThrownBy(() -> service.join(join(1))).isInstanceOf(WaitlistException.class).hasMessageContaining("already");

        when(waitlist.findActive(typeId, "buyer@x.com")).thenReturn(Optional.empty());
        when(waitlist.countActiveByOwner("buyer@x.com")).thenReturn(5L);
        assertThatThrownBy(() -> service.join(join(1))).isInstanceOf(WaitlistException.class).hasMessageContaining("at most");
    }

    @Test
    void leavingAWaitingEntryJustCancelsIt() {
        UUID id = UUID.randomUUID();
        WaitlistEntry e = WaitlistEntry.builder().entryId(id).ownerEmail("buyer@x.com").status(WaitlistStatus.WAITING).build();
        when(waitlist.findByEntryIdForUpdate(id)).thenReturn(Optional.of(e));
        when(waitlist.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        assertThat(service.leave(id, "BUYER@x.com").getStatus()).isEqualTo(WaitlistStatus.CANCELLED);
        verify(cancelReservation, never()).cancelReservation(any());
    }

    @Test
    void decliningAnOfferReleasesItsHeldTickets() {
        UUID id = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        WaitlistEntry e = WaitlistEntry.builder().entryId(id).ownerEmail("buyer@x.com").status(WaitlistStatus.OFFERED).reservationId(reservationId).build();
        when(waitlist.findByEntryIdForUpdate(id)).thenReturn(Optional.of(e));
        when(waitlist.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        service.leave(id, "buyer@x.com");
        verify(cancelReservation).cancelReservation(new CancelReservationCommand(reservationId, "waitlist offer declined"));
    }

    @Test
    void someoneElsesEntryLooksMissingAndFinishedEntriesCannotBeLeft() {
        UUID id = UUID.randomUUID();
        when(waitlist.findByEntryIdForUpdate(id)).thenReturn(Optional.of(WaitlistEntry.builder().entryId(id).ownerEmail("other@x.com").status(WaitlistStatus.WAITING).build()));
        assertThatThrownBy(() -> service.leave(id, "buyer@x.com")).isInstanceOf(WaitlistEntryNotFoundException.class);

        UUID done = UUID.randomUUID();
        when(waitlist.findByEntryIdForUpdate(done)).thenReturn(Optional.of(WaitlistEntry.builder().entryId(done).ownerEmail("buyer@x.com").status(WaitlistStatus.CONVERTED).build()));
        assertThatThrownBy(() -> service.leave(done, "buyer@x.com")).isInstanceOf(WaitlistException.class);
    }

    @Test
    void decliningAnOfferThatAPaymentProtectsFailsAndKeepsTheEntryOffered() {
        UUID id = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        WaitlistEntry e = WaitlistEntry.builder().entryId(id).ownerEmail("buyer@x.com").status(WaitlistStatus.OFFERED).reservationId(reservationId).build();
        when(waitlist.findByEntryIdForUpdate(id)).thenReturn(Optional.of(e));
        when(cancelReservation.cancelReservation(any())).thenReturn(com.ticketing.catalog.application.port.CancelOutcome.PROTECTED);

        assertThatThrownBy(() -> service.leave(id, "buyer@x.com")).isInstanceOf(WaitlistException.class);

        assertThat(e.getStatus()).isEqualTo(WaitlistStatus.OFFERED); // never silently cancelled
        verify(waitlist, never()).save(any(WaitlistEntry.class));
    }
}
