package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.CouponRepositoryPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Resolves a reservation on payment failure (or, via {@code ExpireReservationsJob}, on reservation
 * timeout - same outcome, different trigger and {@code reason} text): every ticket still
 * RESERVED in the group transitions to {@link TicketStatus#CANCELLED} and its held quota is
 * released from {@code reservedCount} - NOT added to {@code issuedCount}, since no ticket was ever
 * actually issued.
 * <p>
 * Idempotent by construction, same reasoning as {@link ConfirmReservationApplicationService}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class CancelReservationApplicationService implements CancelReservationUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final CouponRepositoryPort couponRepositoryPort;
    private final ReservationPaymentGuardPort paymentGuard;
    private final AuditPort audit;

    @Override
    public CancelOutcome cancelReservation(CancelReservationCommand command) {
        ticketRepositoryPort.lockReservation(command.reservationId());
        List<Ticket> reservedTickets = ticketRepositoryPort.findByReservationId(command.reservationId()).stream()
                .filter(ticket -> ticket.getStatus() == TicketStatus.RESERVED)
                .toList();
        if (reservedTickets.isEmpty()) {
            log.info("Reservation {} has no tickets still RESERVED - already resolved or unknown, ignoring",
                    command.reservationId());
            return CancelOutcome.NOTHING_TO_RELEASE;
        }
        if (!command.ignorePaymentGuard() && paymentGuard.protectsFromCancellation(command.reservationId())) {
            return CancelOutcome.PROTECTED;
        }

        UUID ticketTypeId = reservedTickets.get(0).getTicketTypeId();
        TicketType ticketType = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(ticketTypeId)
                .orElseThrow(() -> new TicketTypeNotFoundException(ticketTypeId));

        for (Ticket ticket : reservedTickets) {
            ticket.setStatus(TicketStatus.CANCELLED);
            ticket.setStatusReason(command.reason());
            ticketRepositoryPort.save(ticket);
        }

        ticketType.setReservedCount(ticketType.getReservedCount() - reservedTickets.size());
        ticketTypeRepositoryPort.save(ticketType);

        // A redemption is held per reservation; giving the reservation up gives the redemption back.
        UUID couponId = reservedTickets.get(0).getCouponId();
        if (couponId != null) {
            couponRepositoryPort.findByCouponIdForUpdate(couponId).ifPresent(coupon -> {
                coupon.setRedeemedCount(Math.max(0, coupon.getRedeemedCount() - 1));
                couponRepositoryPort.save(coupon);
            });
        }

        // AE-RSV-003 (every release path: buyer, expiry job, failed payment, refund, event cancellation, waitlist decline), same transaction,
        // last statement. The free-text reason is mapped to a closed code and never copied.
        audit.recordOnce(AuditIds.transition("RESERVATION", command.reservationId(), "CANCELLED"),
                AuditFact.success("RESERVATION_EXPIRED_OR_CANCELLED", audit.currentActor(), "RESERVATION", command.reservationId())
                        .scope(reservedTickets.get(0).getEventId()).reason(reasonCode(command.reason()))
                        .before("status", TicketStatus.RESERVED).after("status", TicketStatus.CANCELLED)
                        // coupon_id (BATCH-09 F-B09-04): the UUID of the coupon whose redemption was just returned; absent when none was applied.
                        .metadata(couponId == null ? new Object[]{"ticket_count", reservedTickets.size()} : new Object[]{"ticket_count", reservedTickets.size(), "coupon_id", couponId}).build());

        log.info("Cancelled reservation {} ({} ticket(s)): {}",
                command.reservationId(), reservedTickets.size(), command.reason());
        return CancelOutcome.CANCELLED;
    }

    /** Closed vocabulary for the audit reason code; anything unrecognised is OTHER (the original text is never emitted). */
    static String reasonCode(String reason) {
        String r = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);
        if (r.contains("expired")) return "RESERVATION_EXPIRED";
        if (r.contains("event cancelled")) return "EVENT_CANCELLED";
        if (r.contains("refunded")) return "PAYMENT_REFUNDED";
        if (r.contains("waitlist")) return "WAITLIST_OFFER_DECLINED";
        if (r.startsWith("payment failed")) return "PAYMENT_FAILED";
        if (r.contains("by buyer")) return "BUYER_CANCELLED";
        return "OTHER";
    }
}
