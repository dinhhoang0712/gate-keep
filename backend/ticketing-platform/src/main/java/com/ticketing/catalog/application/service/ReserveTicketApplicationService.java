package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.CouponRepositoryPort;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistRepositoryPort;
import com.ticketing.catalog.domain.event.TicketReservedEvent;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidCouponException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TooManyActiveReservationsException;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.model.Coupon;
import com.ticketing.catalog.domain.model.PriceCalculator;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Reserves N tickets of a given ticket type in a single transaction: row-locks the ticket type
 * ({@link TicketTypeRepositoryPort#findByTicketTypeIdForUpdate}) so concurrent purchases of the
 * last few remaining tickets cannot both pass the quota check and oversell - same locking
 * strategy the old direct-issue flow used, just guarding {@code issuedCount + reservedCount}
 * instead of {@code issuedCount} alone (see {@link TicketType#hasRemainingQuota}).
 * <p>
 * Unlike the old direct-issue flow, this does NOT sign a QR payload or set {@code issuedAt} - the
 * ticket sits in {@link TicketStatus#RESERVED}, holding its share of quota via {@code
 * reservedCount}, until {@link ConfirmReservationApplicationService} (payment succeeded) or
 * {@link CancelReservationApplicationService} (payment failed, or {@code ExpireReservationsJob}
 * on timeout) resolves it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ReserveTicketApplicationService implements ReserveTicketUseCase {

    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final TicketRepositoryPort ticketRepositoryPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final CouponRepositoryPort couponRepositoryPort;
    private final WaitlistRepositoryPort waitlistRepositoryPort;
    private final java.time.Clock clock;
    private final ReservationLockPort locks;
    private final AuditPort audit;

    /** Cap on tickets one buyer account may hold RESERVED at once - the buyer endpoints are anonymous, so
     * without this one address could lock up an entire ticket type for the whole hold window. */
    @Value("${ticketing.reservation.max-active-per-email:10}")
    private int maxActivePerEmail;

    @Value("${ticketing.reservation.expiry-minutes:10}")
    private long reservationExpiryMinutes;

    @Override
    public ReservationResult reserveTickets(ReserveTicketCommand command) {
        // D-11: bound every lock wait of this transaction (-> 503 and a clean rollback, never a false business conflict).
        locks.applyLockTimeout();
        String owner = command.ownerEmail().trim().toLowerCase();
        // Scalar projection only: no TicketType entity enters the persistence context before its row lock (F04-03).
        var preview = ticketTypeRepositoryPort.findPreviewByTicketTypeId(command.ticketTypeId())
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));

        // Lock hierarchy: L0 (waitlist entry, held by the promoter) -> A (account) -> G/L1 (event) -> L3 (ticket type).
        // A serialises every path that can raise this account's RESERVED count; the cap itself is evaluated later, at
        // its place in the validation precedence (404 -> 409 lifecycle/window -> 429 cap -> 409 quota -> 409 waitlist -> 400 coupon).
        locks.lockAccount(owner);
        var event = eventRepositoryPort.lockShared(preview.eventId())
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));
        // D-09: a DRAFT event is hidden from buyers - it must look exactly like a missing one (404), not leak as a 409.
        if (event.getStatus() == com.ticketing.catalog.domain.model.EventStatus.DRAFT) {
            throw new TicketTypeNotFoundException(command.ticketTypeId());
        }
        Instant now = clock.instant();
        if (!event.isOpenForSales(now)) {
            throw new EventNotOpenException(event.getEventId());
        }
        assertWithinAccountCap(owner, command.quantity(), preview.bundleSize());

        TicketType ticketType = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(command.ticketTypeId())
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));
        if (!preview.eventId().equals(ticketType.getEventId())) {
            throw new TicketTypeNotFoundException(command.ticketTypeId());
        }
        if (ticketType.getBundleSize() != preview.bundleSize()) { // edited between preview and lock: re-judge the cap
            assertWithinAccountCap(owner, command.quantity(), ticketType.getBundleSize());
        }
        int ticketCount = Math.multiplyExact(command.quantity(), ticketType.getBundleSize());

        if (!ticketType.hasRemainingQuota(ticketCount)) {
            int remaining = ticketType.getQuota() - ticketType.getIssuedCount() - ticketType.getReservedCount();
            throw new TicketTypeSoldOutException(command.ticketTypeId(), ticketCount, remaining);
        }

        if (!command.fromWaitlist()) {
            // Quota that just freed up belongs to the people already in line, not to whoever clicks first.
            int remaining = ticketType.getQuota() - ticketType.getIssuedCount() - ticketType.getReservedCount();
            // Only entries the waitlist could serve from what is free right now count: an entry wanting more than
            // is free cannot use these tickets, and must not keep them off sale.
            long waiting = waitlistRepositoryPort.sumWaitingQuantityFitting(ticketType.getTicketTypeId(), remaining / ticketType.getBundleSize())
                    * ticketType.getBundleSize();
            if (waiting > 0 && remaining - waiting < ticketCount) {
                throw new TicketTypeSoldOutException(command.ticketTypeId(), ticketCount, (int) Math.max(0, remaining - waiting));
            }
        }

        Coupon coupon = null;
        if (command.couponCode() != null && !command.couponCode().isBlank()) {
            // Locked so two buyers cannot both take the last redemption.
            coupon = couponRepositoryPort.findByEventIdAndCodeForUpdate(ticketType.getEventId(), command.couponCode().trim().toUpperCase())
                    .orElseThrow(() -> new InvalidCouponException("unknown code"));
            coupon.assertUsableFor(ticketType, now);
        }
        PriceCalculator.Result price = PriceCalculator.price(ticketType.getPriceCents(), ticketType.getBundleSize(), command.quantity(), coupon);

        UUID reservationId = UUID.randomUUID();
        Instant expiresAt = now.plus(Duration.ofMinutes(reservationExpiryMinutes));

        List<Ticket> reserved = new ArrayList<>(ticketCount);
        for (int i = 0; i < ticketCount; i++) {
            reserved.add(reserveOne(ticketType, command, reservationId, now, expiresAt, price.perTicketCents().get(i), coupon));
        }

        ticketType.setReservedCount(ticketType.getReservedCount() + ticketCount);
        ticketTypeRepositoryPort.save(ticketType);
        if (coupon != null) {
            coupon.setRedeemedCount(coupon.getRedeemedCount() + 1);
            couponRepositoryPort.save(coupon);
        }

        // AE-RSV-001 (SUCCESS only; refusals are not recorded, see the coverage matrix): same transaction, last statement.
        audit.record(AuditFact.success("RESERVATION_CREATED", audit.currentActor(), "RESERVATION", reservationId).scope(ticketType.getEventId())
                .after("status", TicketStatus.RESERVED, "ticket_count", ticketCount, "total_cents", price.totalCents(),
                        "discount_cents", price.discountCents(), "coupon_applied", coupon != null)
                // coupon_id (BATCH-09 F-B09-04) is the coupon's UUID, never its code, and only when one was applied (older events simply lack the key).
                .metadata(coupon == null
                        ? new Object[]{"ticket_type_id", ticketType.getTicketTypeId(), "source", command.fromWaitlist() ? "WAITLIST" : "BUYER"}
                        : new Object[]{"ticket_type_id", ticketType.getTicketTypeId(), "source", command.fromWaitlist() ? "WAITLIST" : "BUYER", "coupon_id", coupon.getCouponId()}).build());

        log.info("Reserved {} ticket(s) of type {} under reservation {}{}", ticketCount, ticketType.getTicketTypeId(), reservationId,
                coupon == null ? "" : " with coupon " + coupon.getCode());
        return new ReservationResult(reservationId, reserved, price.totalCents(), price.discountCents());
    }

    /** The cap counts physical RESERVED tickets of the account (not reservations or bundles); caller holds lock A. */
    private void assertWithinAccountCap(String owner, int quantity, int bundleSize) {
        long wanted = Math.multiplyExact((long) quantity, (long) Math.max(1, bundleSize));
        long active = ticketRepositoryPort.countActiveReservationsByOwner(owner);
        if (Math.addExact(active, wanted) > maxActivePerEmail) {
            throw new TooManyActiveReservationsException(maxActivePerEmail);
        }
    }

    private Ticket reserveOne(TicketType ticketType, ReserveTicketCommand command, UUID reservationId,
                               Instant now, Instant expiresAt, long priceCents, Coupon coupon) {
        UUID ticketId = UUID.randomUUID();
        Ticket ticket = Ticket.builder()
                .ticketId(ticketId)
                .ticketTypeId(ticketType.getTicketTypeId())
                .eventId(ticketType.getEventId())
                .ownerEmail(command.ownerEmail().trim().toLowerCase())
                .holderName(command.holderName())
                .holderEmail(command.holderEmail())
                .status(TicketStatus.RESERVED)
                .reservationId(reservationId)
                .reservationExpiresAt(expiresAt)
                .validFrom(ticketType.getValidFrom())
                .validUntil(ticketType.getValidUntil())
                .maxEntries(ticketType.getMaxEntries())
                .priceCents(priceCents)
                .couponId(coupon == null ? null : coupon.getCouponId())
                .createdAt(now)
                .build();
        Ticket saved = ticketRepositoryPort.save(ticket);

        outboxEventPublisherPort.publish(
                ticketId.toString(),
                "ticket-reserved",
                "ticket-reserved",
                new TicketReservedEvent(
                        UUID.randomUUID(),
                        ticketId,
                        reservationId,
                        ticketType.getEventId(),
                        ticketType.getTicketTypeId(),
                        expiresAt,
                        now));

        return saved;
    }
}
