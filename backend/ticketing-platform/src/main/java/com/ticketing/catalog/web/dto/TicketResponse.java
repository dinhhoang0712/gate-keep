package com.ticketing.catalog.web.dto;

import com.ticketing.catalog.application.port.TicketAvailability;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Ticket view. The credential ({@code qrPayload}) is disclosed ONLY when the server judges the ticket usable
 * ({@code canDisplayQr}); the capability fields are advisory (every mutation re-validates). {@code statusReason}
 * is sanitised for owners: raw reasons may name other people (a transfer recipient) or internal notes, and are
 * returned verbatim only to event managers / ADMIN.
 */
public record TicketResponse(
        UUID ticketId,
        UUID ticketTypeId,
        UUID eventId,
        String ownerEmail,
        String holderName,
        String holderEmail,
        String status,
        String statusReason,
        UUID reservationId,
        Instant reservationExpiresAt,
        Instant issuedAt,
        Instant validFrom,
        Instant validUntil,
        String qrPayload,
        String source,
        int maxEntries,
        int transferCount,
        long priceCents,
        // --- additive (BATCH-06) ---
        Boolean canDisplayQr,
        Boolean canTransfer,
        Boolean canResend,
        Boolean canVoid,
        String unavailableReasonCode,
        Instant transferDeadline,
        Integer remainingTransfers,
        Boolean financialProtection,
        Boolean nonFinancial,
        UUID rootTicketId,
        UUID transferredFrom,
        // --- additive (BATCH-13 WP-BE-02): null unless the caller is the owner / ADMIN reading it and the event is known ---
        EventSummary event
) {
    /**
     * What a ticket holder needs to recognise the event, available for every lifecycle state (published, ended, cancelled): the public
     * event endpoint answers 404 once an event has ended or been cancelled, which is exactly when a holder still needs it.
     * Deliberately excludes the organizer, the cancelling actor and the cancel reason's free text.
     */
    public record EventSummary(UUID eventId, String name, String venue, Instant startsAt, Instant endsAt, String status,
                               String bannerUrl, Instant cancelledAt) {
        public static EventSummary from(Event e) {
            return new EventSummary(e.getEventId(), e.getName(), e.getVenue(), e.getStartsAt(), e.getEndsAt(), e.getStatus().name(),
                    EventResponse.safeBanner(e.getBannerUrl()), e.getCancelledAt());
        }
    }

    /** Same ticket with its event summary attached (null leaves the field absent-valued, as for an unknown event). */
    public TicketResponse withEvent(EventSummary summary) {
        return new TicketResponse(ticketId, ticketTypeId, eventId, ownerEmail, holderName, holderEmail, status, statusReason,
                reservationId, reservationExpiresAt, issuedAt, validFrom, validUntil, qrPayload, source, maxEntries, transferCount, priceCents,
                canDisplayQr, canTransfer, canResend, canVoid, unavailableReasonCode, transferDeadline, remainingTransfers, financialProtection,
                nonFinancial, rootTicketId, transferredFrom, summary);
    }

    /** For listings shown to someone who is not the ticket's holder (an organizer): the QR is the holder's. */
    public TicketResponse withoutQr() {
        return new TicketResponse(ticketId, ticketTypeId, eventId, ownerEmail, holderName, holderEmail, status, statusReason,
                reservationId, reservationExpiresAt, issuedAt, validFrom, validUntil, null, source, maxEntries, transferCount, priceCents,
                false, canTransfer, canResend, canVoid, unavailableReasonCode, transferDeadline, remainingTransfers, financialProtection, nonFinancial,
                rootTicketId, transferredFrom, event);
    }

    /** Conservative projection without server context (e.g. a just-created RESERVED ticket): never discloses a credential. */
    public static TicketResponse from(Ticket ticket) {
        return build(ticket, null, true);
    }

    /** Owner / ADMIN-detail view: credential only when {@code availability.canDisplayQr()}. */
    public static TicketResponse forOwner(Ticket ticket, TicketAvailability availability, boolean admin) {
        return build(ticket, availability, !admin);
    }

    /** Organizer/ADMIN management view: never a credential; raw reason kept. */
    public static TicketResponse forManager(Ticket ticket, TicketAvailability availability) {
        return build(ticket, availability, false).withoutQr();
    }

    private static TicketResponse build(Ticket t, TicketAvailability a, boolean sanitizeReason) {
        boolean showQr = a != null && a.canDisplayQr();
        return new TicketResponse(t.getTicketId(), t.getTicketTypeId(), t.getEventId(), t.getOwnerEmail(), t.getHolderName(), t.getHolderEmail(),
                t.getStatus().name(), sanitizeReason ? neutralReason(t) : t.getStatusReason(), t.getReservationId(), t.getReservationExpiresAt(),
                t.getIssuedAt(), t.getValidFrom(), t.getValidUntil(), showQr ? t.getQrPayload() : null, t.getSource(), t.getMaxEntries(),
                t.getTransferCount(), t.getPriceCents(),
                a == null ? null : a.canDisplayQr(), a == null ? null : a.canTransfer(), a == null ? null : a.canResend(), a == null ? null : a.canVoid(),
                a == null ? null : a.unavailableReasonCode(), a == null ? null : a.transferDeadline(), a == null ? null : a.remainingTransfers(),
                a == null ? null : a.financialProtection(), a == null ? null : a.nonFinancial(), t.getRootTicketId(), t.getTransferredFrom(), null);
    }

    /** Owner-safe reason: a code-like description, never free text typed by someone else. */
    private static String neutralReason(Ticket t) {
        if (t.getStatus() == TicketStatus.ISSUED && "GUEST".equals(t.getSource())) {
            return "guest invitation";
        }
        return switch (t.getStatus()) {
            case TRANSFERRED -> "transferred";
            case VOID -> "voided";
            case REFUNDED -> "refunded";
            default -> t.getStatusReason(); // system-generated (payment failed, hold expired, buyer cancelled)
        };
    }
}
