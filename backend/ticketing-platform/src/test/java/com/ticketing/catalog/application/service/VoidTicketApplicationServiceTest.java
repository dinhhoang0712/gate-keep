package com.ticketing.catalog.application.service;

import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.domain.event.TicketVoidedEvent;
import com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VoidTicketApplicationServiceTest {

    @Mock
    private TicketRepositoryPort ticketRepositoryPort;
    @Mock
    private OutboxEventPublisherPort outboxEventPublisherPort;
    @Mock
    private com.ticketing.shared.application.port.TicketUsagePort usage;
    @Mock
    private com.ticketing.shared.application.port.RefundClaimGuardPort refundClaims;
    @Mock
    private com.ticketing.catalog.application.port.ReservationPaymentGuardPort payments;

    private VoidTicketApplicationService service;

    private final UUID ticketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new VoidTicketApplicationService(ticketRepositoryPort, outboxEventPublisherPort, usage, refundClaims, payments, new com.ticketing.support.RecordingAuditPort(), org.mockito.Mockito.mock(com.ticketing.catalog.application.port.EventRepositoryPort.class));
    }

    private Ticket issuedTicket() {
        Instant now = Instant.now();
        return Ticket.builder()
                .id(1L)
                .ticketId(ticketId)
                .ticketTypeId(UUID.randomUUID())
                .eventId(UUID.randomUUID())
                .status(TicketStatus.ISSUED)
                .issuedAt(now)
                .validFrom(now)
                .validUntil(now.plusSeconds(3600))
                .qrPayload("signed-payload")
                .createdAt(now)
                .build();
    }

    @Test
    void transitionsIssuedTicketToVoidAndWritesOutboxEvent() {
        Ticket ticket = issuedTicket();
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        when(ticketRepositoryPort.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(usage.usageEstablishable(any())).thenReturn(true);
        when(usage.voidIfUnused(any(), any())).thenReturn(true);

        Ticket result = service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "duplicate purchase"));

        assertThat(result.getStatus()).isEqualTo(TicketStatus.VOID);
        assertThat(result.getStatusReason()).isEqualTo("duplicate purchase");

        ArgumentCaptor<TicketVoidedEvent> captor = ArgumentCaptor.forClass(TicketVoidedEvent.class);
        verify(outboxEventPublisherPort).publish(eq(ticketId.toString()), eq("ticket-voided"), eq("ticket-voided"), captor.capture());
        assertThat(captor.getValue().status()).isEqualTo("VOID");
        assertThat(captor.getValue().reason()).isEqualTo("duplicate purchase");
        assertThat(captor.getValue().ticketId()).isEqualTo(ticketId);
    }

    @Test
    void rejectsVoidingATicketThatIsAlreadyVoidOrRefunded() {
        Ticket ticket = issuedTicket();
        ticket.setStatus(TicketStatus.REFUNDED);
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));

        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "retry")))
                .isInstanceOf(InvalidTicketStatusTransitionException.class);

        verifyNoInteractions(outboxEventPublisherPort);
    }

    @Test
    void rejectsVoidingATicketThatDoesNotExist() {
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "x")))
                .isInstanceOf(TicketNotFoundException.class);
    }

    /** F6-03 / DEC-B06-04: REFUNDED can never be assigned manually - rejected deterministically, nothing changes, not reinterpreted as VOID. */
    @Test
    void manualRefundedIsRejectedDeterministicallyAndNeverReinterpretedAsVoid() {
        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.REFUNDED, "money back")))
                .isInstanceOfSatisfying(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class,
                        e -> assertThat(e.getCode()).isEqualTo("MANUAL_REFUNDED_NOT_ALLOWED"));
        verifyNoInteractions(ticketRepositoryPort, outboxEventPublisherPort, usage);
    }

    @Test
    void transferredCannotBeSetThroughThisEndpointEither() {
        Ticket ticket = issuedTicket();
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.TRANSFERRED, "x")))
                .isInstanceOf(InvalidTicketStatusTransitionException.class);
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ISSUED);
    }

    /** F6-04 / DEC-B06-06: a ticket with accepted admission is not voided as if unused. */
    @Test
    void aUsedTicketCannotBeVoided() {
        Ticket ticket = issuedTicket();
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        when(usage.usageEstablishable(any())).thenReturn(true);
        when(usage.voidIfUnused(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "late fraud")))
                .isInstanceOfSatisfying(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class,
                        e -> assertThat(e.getCode()).isEqualTo("ALREADY_USED"));
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ISSUED);
        verifyNoInteractions(outboxEventPublisherPort);
    }

    @Test
    void unknownOfflineUsageIsNotTreatedAsUnused() {
        Ticket ticket = issuedTicket();
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        when(usage.usageEstablishable(any())).thenReturn(false);
        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "x")))
                .isInstanceOfSatisfying(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class,
                        e -> assertThat(e.getCode()).isEqualTo("USAGE_UNCERTAIN"));
        org.mockito.Mockito.verify(usage, org.mockito.Mockito.never()).voidIfUnused(any(), any());
    }

    @Test
    void anActiveRefundClaimBlocksTheVoid() {
        Ticket ticket = issuedTicket();
        UUID reservation = UUID.randomUUID();
        ticket.setReservationId(reservation);
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        when(refundClaims.hasActiveRefundClaim(reservation)).thenReturn(true);
        assertThatThrownBy(() -> service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "x")))
                .isInstanceOfSatisfying(com.ticketing.catalog.domain.exception.TicketNotTransferableException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REFUND_IN_PROGRESS"));
        verifyNoInteractions(usage);
    }

    @Test
    void theActorIsRecordedInTheAuditReason() {
        Ticket ticket = issuedTicket();
        when(ticketRepositoryPort.findByTicketIdForUpdate(ticketId)).thenReturn(Optional.of(ticket));
        when(ticketRepositoryPort.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(usage.usageEstablishable(any())).thenReturn(true);
        when(usage.voidIfUnused(any(), any())).thenReturn(true);
        Ticket result = service.voidTicket(new VoidTicketCommand(ticketId, TicketStatus.VOID, "fraud", "admin@x.com"));
        assertThat(result.getStatusReason()).isEqualTo("fraud [by admin@x.com]");
    }
}
