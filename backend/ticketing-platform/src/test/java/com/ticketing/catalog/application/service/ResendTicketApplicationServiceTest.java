package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.domain.event.TicketResendRequestedEvent;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotResendableException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResendTicketApplicationServiceTest {

    @Mock
    private GetTicketUseCase getTicketUseCase;
    @Mock
    private OutboxEventPublisherPort outboxEventPublisherPort;
    @Mock
    private com.ticketing.catalog.application.port.TicketAvailabilityUseCase availability;
    private ResendTicketApplicationService service;
    private final UUID ticketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ResendTicketApplicationService(getTicketUseCase, outboxEventPublisherPort, availability, new com.ticketing.support.RecordingAuditPort());
    }

    private Ticket ticket(TicketStatus status) {
        return Ticket.builder().ticketId(ticketId).ticketTypeId(UUID.randomUUID()).eventId(UUID.randomUUID())
                .holderName("Holder").holderEmail("holder@example.com").qrPayload("kid.payload.sig")
                .status(status).validFrom(Instant.now()).validUntil(Instant.now().plusSeconds(3600)).issuedAt(Instant.now()).build();
    }

    @Test
    void anIssuedTicketIsRequeuedForEmailWithItsExactQrPayload() {
        Ticket issued = ticket(TicketStatus.ISSUED);
        when(getTicketUseCase.getTicketVisibleTo(ticketId, "buyer@example.com", false)).thenReturn(issued);
        when(availability.availabilityOf(issued)).thenReturn(new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, false, null, null, 2, false, false));

        service.resendTicket(ticketId, "buyer@example.com", false);

        ArgumentCaptor<TicketResendRequestedEvent> captor = ArgumentCaptor.forClass(TicketResendRequestedEvent.class);
        verify(outboxEventPublisherPort).publish(eq(ticketId.toString()), eq("ticket-resend-requested"), eq("ticket-resend-requested"), captor.capture());
        assertThat(captor.getValue().holderEmail()).isEqualTo("holder@example.com");
        assertThat(captor.getValue().qrPayload()).isEqualTo("kid.payload.sig");
    }

    @Test
    void aTicketThatIsNotIssuedCannotBeResent() {
        when(getTicketUseCase.getTicketVisibleTo(ticketId, "buyer@example.com", false)).thenReturn(ticket(TicketStatus.VOID));

        assertThatThrownBy(() -> service.resendTicket(ticketId, "buyer@example.com", false))
                .isInstanceOf(TicketNotResendableException.class);
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    @Test
    void someoneElsesTicketIsNeverResent() {
        when(getTicketUseCase.getTicketVisibleTo(ticketId, "attacker@example.com", false)).thenThrow(new TicketNotFoundException(ticketId));

        assertThatThrownBy(() -> service.resendTicket(ticketId, "attacker@example.com", false))
                .isInstanceOf(TicketNotFoundException.class);
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    /** F6-11: an ISSUED ticket whose credential the gate would refuse (refund in progress / cancelled event) is not re-sent. */
    @Test
    void aFinanciallyProtectedTicketIsNotResent() {
        Ticket issued = ticket(TicketStatus.ISSUED);
        when(getTicketUseCase.getTicketVisibleTo(ticketId, "buyer@example.com", false)).thenReturn(issued);
        when(availability.availabilityOf(issued)).thenReturn(new com.ticketing.catalog.application.port.TicketAvailability(false, true, false, false, "REFUND_IN_PROGRESS", null, 2, true, false));

        assertThatThrownBy(() -> service.resendTicket(ticketId, "buyer@example.com", false))
                .isInstanceOfSatisfying(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REFUND_IN_PROGRESS"));
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    /** TC-TKT-04-04: an ADMIN resend goes to the PERSISTED holder email, with exactly one delivery request. */
    @Test
    void anAdminResendTargetsOnlyThePersistedHolderEmailWithASingleDeliveryRequest() {
        Ticket issued = ticket(TicketStatus.ISSUED);
        when(getTicketUseCase.getTicketVisibleTo(ticketId, "admin@example.com", true)).thenReturn(issued);
        when(availability.availabilityOf(issued)).thenReturn(new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false));

        service.resendTicket(ticketId, "admin@example.com", true);

        ArgumentCaptor<TicketResendRequestedEvent> captor = ArgumentCaptor.forClass(TicketResendRequestedEvent.class);
        verify(outboxEventPublisherPort, org.mockito.Mockito.times(1)).publish(eq(ticketId.toString()), eq("ticket-resend-requested"), eq("ticket-resend-requested"), captor.capture());
        assertThat(captor.getValue().holderEmail()).isEqualTo("holder@example.com").isNotEqualTo("admin@example.com");
    }
}
