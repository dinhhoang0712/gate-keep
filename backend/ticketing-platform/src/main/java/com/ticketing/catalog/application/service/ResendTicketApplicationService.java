package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ResendTicketUseCase;
import com.ticketing.catalog.domain.event.TicketResendRequestedEvent;
import com.ticketing.catalog.domain.exception.TicketNotResendableException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ResendTicketApplicationService implements ResendTicketUseCase {

    private final GetTicketUseCase getTicketUseCase;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final com.ticketing.catalog.application.port.TicketAvailabilityUseCase availability;
    private final AuditPort audit;

    @Override
    public void resendTicket(UUID ticketId, String requesterEmail, boolean admin) {
        Ticket ticket = getTicketUseCase.getTicketVisibleTo(ticketId, requesterEmail, admin);
        if (ticket.getStatus() != TicketStatus.ISSUED) {
            throw new TicketNotResendableException(ticketId, ticket.getStatus());
        }
        // A credential the gate would refuse (refund in progress, event cancelled) is not re-sent; earlier emails cannot be recalled,
        // the server-side gate stays authoritative.
        var a = availability.availabilityOf(ticket);
        if (!a.canResend()) {
            throw new com.ticketing.catalog.domain.exception.TicketNotTransferableException(
                    a.unavailableReasonCode() == null ? "NOT_RESENDABLE" : a.unavailableReasonCode(),
                    "This ticket cannot be re-sent right now");
        }
        outboxEventPublisherPort.publish(
                ticketId.toString(),
                "ticket-resend-requested",
                "ticket-resend-requested",
                new TicketResendRequestedEvent(
                        UUID.randomUUID(), ticketId, ticket.getEventId(), ticket.getTicketTypeId(),
                        ticket.getHolderName(), ticket.getHolderEmail(), ticket.getQrPayload(),
                        ticket.getValidFrom(), ticket.getValidUntil(), ticket.getIssuedAt()));
        // AE-CAT-006: same transaction as the outbox request. The recipient address and the QR payload are never copied.
        audit.record(AuditFact.success("TICKET_RESENT", audit.currentActor(), "TICKET", ticketId).scope(ticket.getEventId())
                .metadata("requester_role", admin ? "ADMIN" : "OWNER").build());
        log.info("Ticket {} resend requested by {}", ticketId, admin ? "an admin" : "its owner");
    }
}
