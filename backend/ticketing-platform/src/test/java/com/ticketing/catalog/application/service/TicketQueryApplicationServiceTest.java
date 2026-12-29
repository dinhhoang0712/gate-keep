package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TicketQueryApplicationServiceTest {

    @Mock
    private TicketRepositoryPort ticketRepositoryPort;
    @Mock
    private EventRepositoryPort eventRepositoryPort;
    private TicketQueryApplicationService service;
    private final UUID ticketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new TicketQueryApplicationService(ticketRepositoryPort, eventRepositoryPort);
    }

    private Ticket ticketOwnedBy(String owner) {
        return Ticket.builder().ticketId(ticketId).ownerEmail(owner).build();
    }

    @Test
    void theOwnerSeesTheirTicketRegardlessOfEmailCase() {
        when(ticketRepositoryPort.findByTicketId(ticketId)).thenReturn(Optional.of(ticketOwnedBy("buyer@example.com")));
        assertThat(service.getTicketVisibleTo(ticketId, "BUYER@Example.com", false).getTicketId()).isEqualTo(ticketId);
    }

    @Test
    void anotherBuyerGetsTheSameNotFoundAsForAMissingTicket() {
        when(ticketRepositoryPort.findByTicketId(ticketId)).thenReturn(Optional.of(ticketOwnedBy("buyer@example.com")));
        assertThatThrownBy(() -> service.getTicketVisibleTo(ticketId, "attacker@example.com", false))
                .isInstanceOf(TicketNotFoundException.class);
    }

    @Test
    void anAdminSeesAnyTicketIncludingLegacyAnonymousOnes() {
        when(ticketRepositoryPort.findByTicketId(ticketId)).thenReturn(Optional.of(ticketOwnedBy(null)));
        assertThat(service.getTicketVisibleTo(ticketId, "admin@example.com", true)).isNotNull();
    }

    @Test
    void aLegacyTicketWithNoOwnerIsInvisibleToEveryBuyer() {
        when(ticketRepositoryPort.findByTicketId(ticketId)).thenReturn(Optional.of(ticketOwnedBy(null)));
        assertThatThrownBy(() -> service.getTicketVisibleTo(ticketId, "buyer@example.com", false))
                .isInstanceOf(TicketNotFoundException.class);
    }

    @Test
    void myTicketsQueriesByTheNormalizedOwner() {
        var page = PageRequest.of(0, 20);
        when(ticketRepositoryPort.findByOwner("buyer@example.com", page)).thenReturn(new PageImpl<>(List.of(ticketOwnedBy("buyer@example.com"))));

        assertThat(service.listMyTickets("  Buyer@Example.com ", page).getContent()).hasSize(1);
        verify(ticketRepositoryPort).findByOwner("buyer@example.com", page);
    }

    @Test
    void eventsOfResolvesAllDistinctEventsInOneQueryIncludingCancelledAndEnded() {
        UUID live = UUID.randomUUID(), cancelled = UUID.randomUUID(), ended = UUID.randomUUID();
        when(eventRepositoryPort.findAllByEventIds(List.of(live, cancelled, ended))).thenReturn(List.of(
                Event.builder().eventId(live).status(EventStatus.PUBLISHED).build(),
                Event.builder().eventId(cancelled).status(EventStatus.CANCELLED).build(),
                Event.builder().eventId(ended).status(EventStatus.PUBLISHED).build()));

        // duplicates and nulls collapse; exactly one repository call regardless of how many tickets share an event
        var result = service.eventsOf(java.util.Arrays.asList(live, cancelled, live, ended, null, cancelled));

        assertThat(result).containsOnlyKeys(live, cancelled, ended);
        assertThat(result.get(cancelled).getStatus()).isEqualTo(EventStatus.CANCELLED);
        org.mockito.Mockito.verify(eventRepositoryPort, org.mockito.Mockito.times(1)).findAllByEventIds(org.mockito.ArgumentMatchers.anyCollection());
    }

    @Test
    void anEventThatNoLongerExistsIsSimplyAbsent() {
        UUID gone = UUID.randomUUID();
        when(eventRepositoryPort.findAllByEventIds(List.of(gone))).thenReturn(List.of());
        assertThat(service.eventsOf(List.of(gone))).isEmpty();
    }
}
