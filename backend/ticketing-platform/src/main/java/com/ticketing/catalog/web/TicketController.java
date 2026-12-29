package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ListMyTicketsUseCase;
import com.ticketing.catalog.application.port.ListTicketsForEventUseCase;
import com.ticketing.catalog.application.port.ResendTicketUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.web.dto.ReservationResponse;
import com.ticketing.catalog.web.dto.ReserveTicketRequest;
import com.ticketing.catalog.web.dto.TicketResponse;
import com.ticketing.catalog.web.dto.TransferTicketRequest;
import com.ticketing.catalog.web.dto.TransferTicketResponse;
import com.ticketing.catalog.web.dto.VoidTicketRequest;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.shared.web.AuthenticatedUser;
import com.ticketing.shared.web.ManagementAccess;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class TicketController {

    private final ReserveTicketUseCase reserveTicketUseCase;
    private final GetTicketUseCase getTicketUseCase;
    private final ListTicketsForEventUseCase listTicketsForEventUseCase;
    private final VoidTicketUseCase voidTicketUseCase;
    private final ListMyTicketsUseCase listMyTicketsUseCase;
    private final ResendTicketUseCase resendTicketUseCase;
    private final ManagementAccess access;
    private final com.ticketing.catalog.application.port.TicketRepositoryPort ticketRepositoryPort;
    private final com.ticketing.catalog.application.port.TicketAvailabilityUseCase availabilityUseCase;
    private final TransferTicketUseCase transferTicketUseCase;
    private final com.ticketing.catalog.application.port.GetReservationUseCase getReservationUseCase;
    private final com.ticketing.catalog.application.port.BuyerCancelReservationUseCase buyerCancelReservationUseCase;
    private final AuditRefusals refusals;
    private final com.ticketing.catalog.application.port.TicketEventLookupUseCase eventLookup;

    /** Off for local demos (no SMTP to verify with); on by default so a real deployment cannot be farmed with throwaway emails. */
    @Value("${ticketing.require-verified-email:true}")
    private boolean requireVerifiedEmail;

    /** Requires a logged-in buyer (any user-service account) - the tickets are owned by the JWT
     * subject, never by anything in the body. Holds quota pending payment; the caller takes the
     * returned reservationId to POST /api/payment/requests next. Tickets become ISSUED (QR signed)
     * only once that payment succeeds, via the payment-completed Kafka listener, not this call. */
    @PostMapping("/api/ticket-types/{ticketTypeId}/reservations")
    public ResponseEntity<ReservationResponse> reserveTickets(@PathVariable UUID ticketTypeId,
                                                               @Valid @RequestBody ReserveTicketRequest request,
                                                               @AuthenticationPrincipal Jwt jwt,
                                                               Authentication authentication) {
        // Refusals (unverified email, sold out, reservation limit, event not open) are audited as RESERVATION_CREATED DENIED outside any transaction.
        var result = refusals.around("RESERVATION_CREATED", "RESERVATION", null, null, () -> {
            AuthenticatedUser.requireVerifiedEmail(jwt, authentication, requireVerifiedEmail);
            return reserveTicketUseCase.reserveTickets(new ReserveTicketCommand(
                    AuthenticatedUser.email(jwt), ticketTypeId, request.quantity(), request.holderName(), request.holderEmail(), request.couponCode()));
        });
        return ResponseEntity.status(HttpStatus.CREATED).body(ReservationResponse.from(result));
    }

    /** Owner only (ADMIN has no bypass); a missing reservation and somebody else's both answer 404. Unverified-email owners keep read access. */
    @GetMapping("/api/reservations/{reservationId}")
    public com.ticketing.catalog.application.port.ReservationView getReservation(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return getReservationUseCase.getReservation(reservationId, AuthenticatedUser.email(jwt));
    }

    /** Owner releases an unpaid hold. 204 on release or on a repeat of an already-released hold; 409 when a payment protects it or it was fulfilled. */
    @PostMapping("/api/reservations/{reservationId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelReservation(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        buyerCancelReservationUseCase.cancel(reservationId, AuthenticatedUser.email(jwt));
    }

    /**
     * Tickets are bound to an email address, so holding the account that happens to carry that address is not enough:
     * whoever registers first with a guest's email (account pre-hijacking) must not receive the QR. Ownership by email is
     * only honoured once Identity (current authority, not the token claim) says the address was verified. ADMIN is exempt
     * because an ADMIN never receives another holder's QR; the flag matches the purchase rule (off for SMTP-less demos).
     */
    private void requireOwnershipProof(Jwt jwt, Authentication authentication) {
        if (!AuthenticatedUser.isAdmin(authentication)) {
            AuthenticatedUser.requireVerifiedEmail(jwt, authentication, requireVerifiedEmail);
        }
    }

    /** Owner or ADMIN only; anyone else gets the same 404 as for a ticket that does not exist. */
    @GetMapping("/api/ticket/{ticketId}")
    public TicketResponse getTicket(@PathVariable UUID ticketId, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        String requester = AuthenticatedUser.email(jwt);
        requireOwnershipProof(jwt, authentication);
        var ticket = getTicketUseCase.getTicketVisibleTo(ticketId, requester, AuthenticatedUser.isAdmin(authentication));
        var availability = availabilityUseCase.availabilityOf(ticket);
        // The credential belongs to the owner; an ADMIN reading someone else's ticket sees its state, never its QR.
        boolean owner = ticket.getOwnerEmail() != null && ticket.getOwnerEmail().equalsIgnoreCase(requester);
        var response = owner ? TicketResponse.forOwner(ticket, availability, false) : TicketResponse.forManager(ticket, availability);
        // Already authorised above (owner or ADMIN): attach the event summary, which stays resolvable after the event ended or was cancelled.
        if (ticket.getEventId() == null) {
            return response;
        }
        var event = eventLookup.eventsOf(java.util.List.of(ticket.getEventId())).get(ticket.getEventId());
        return event == null ? response : response.withEvent(TicketResponse.EventSummary.from(event));
    }

    /** The caller's own tickets, newest first (the sort is fixed server-side). */
    @GetMapping("/api/my/tickets")
    public Page<TicketResponse> myTickets(@AuthenticationPrincipal Jwt jwt, Authentication authentication,
                                          @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        requireOwnershipProof(jwt, authentication);
        var page = listMyTicketsUseCase.listMyTickets(AuthenticatedUser.email(jwt), pageable);
        var availability = availabilityUseCase.availabilityOf(page.getContent());
        // One query for every distinct event on this page (no per-ticket lookup); the tickets are the caller's own.
        var events = eventLookup.eventsOf(page.getContent().stream().map(com.ticketing.catalog.domain.model.Ticket::getEventId).toList());
        return page.map(t -> {
            var response = TicketResponse.forOwner(t, availability.get(t.getTicketId()), false);
            var event = events.get(t.getEventId());
            return event == null ? response : response.withEvent(TicketResponse.EventSummary.from(event));
        });
    }

    /** Re-emails an ISSUED ticket (with its QR) to the holder - for a lost or never-received email. */
    @PostMapping("/api/ticket/{ticketId}/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resendTicket(@PathVariable UUID ticketId, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        requireOwnershipProof(jwt, authentication);
        resendTicketUseCase.resendTicket(ticketId, AuthenticatedUser.email(jwt), AuthenticatedUser.isAdmin(authentication));
    }

    /** Owner only. The recipient gets a new ticket (new QR, emailed to them); this one stops working. */
    @PostMapping("/api/ticket/{ticketId}/transfer")
    public TransferTicketResponse transferTicket(@PathVariable UUID ticketId, @Valid @RequestBody TransferTicketRequest request,
                                                 @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        var created = refusals.around("TICKET_TRANSFERRED", "TICKET", ticketId, null, () -> {
            requireOwnershipProof(jwt, authentication);
            return transferTicketUseCase.transferTicket(new TransferTicketCommand(
                ticketId, AuthenticatedUser.email(jwt), request.toEmail(), request.holderName()));
        });
        return new TransferTicketResponse(ticketId, created.getTicketId(), created.getOwnerEmail());
    }

    @PatchMapping("/api/ticket/{ticketId}/status")
    public TicketResponse voidTicket(@PathVariable UUID ticketId, @Valid @RequestBody VoidTicketRequest request,
                                     @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        var ticket = refusals.around("TICKET_VOIDED", "TICKET", ticketId, null, () -> {
            // An organizer may only void tickets of their own events; anything else looks like a missing ticket.
            UUID eventId = ticketRepositoryPort.findEventIdByTicketId(ticketId)
                    .orElseThrow(() -> new com.ticketing.catalog.domain.exception.TicketNotFoundException(ticketId));
            if (!access.canManage(eventId, jwt, authentication)) {
                throw new com.ticketing.catalog.domain.exception.TicketNotFoundException(ticketId);
            }
            return voidTicketUseCase.voidTicket(new VoidTicketCommand(ticketId, request.status(), request.reason(), AuthenticatedUser.email(jwt)));
        });
        return TicketResponse.forManager(ticket, availabilityUseCase.availabilityOf(ticket));
    }

    @GetMapping("/api/event/{eventId}/tickets")
    public Page<TicketResponse> listTicketsForEvent(@PathVariable UUID eventId, Pageable pageable,
                                                    @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        // Managers see who holds what, never the holders' QR codes (a QR is the ticket).
        var page = listTicketsForEventUseCase.listTicketsForEvent(eventId, pageable);
        var availability = availabilityUseCase.availabilityOf(page.getContent());
        return page.map(t -> TicketResponse.forManager(t, availability.get(t.getTicketId())));
    }
}
