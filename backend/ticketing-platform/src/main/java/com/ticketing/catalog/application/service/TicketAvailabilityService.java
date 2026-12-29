package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.TicketAvailability;
import com.ticketing.catalog.application.port.TicketAvailabilityUseCase;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.RefundClaimGuardPort;
import com.ticketing.shared.application.port.TicketUsagePort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Computes {@link TicketAvailability}. Read-only, takes no lock: it is advisory and never replaces the locked checks. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TicketAvailabilityService implements TicketAvailabilityUseCase {

    private final EventRepositoryPort events;
    private final RefundClaimGuardPort refundClaims;
    private final TicketUsagePort usage;
    private final ReservationPaymentGuardPort payments;
    private final Clock clock;

    @Value("${ticketing.transfer.max-per-ticket:2}")
    private int maxTransfers;
    @Value("${ticketing.transfer.cutoff-minutes-before-start:60}")
    private long cutoffMinutes;

    @Override
    public Map<UUID, TicketAvailability> availabilityOf(List<Ticket> tickets) {
        Map<UUID, Optional<Event>> eventCache = new HashMap<>();
        Map<UUID, TicketAvailability> out = new HashMap<>();
        Instant now = clock.instant();
        for (Ticket t : tickets) {
            Optional<Event> event = eventCache.computeIfAbsent(t.getEventId(), events::findByEventId);
            out.put(t.getTicketId(), compute(t, event.orElse(null), now));
        }
        return out;
    }

    private TicketAvailability compute(Ticket t, Event event, Instant now) {
        boolean claim = t.getReservationId() != null && refundClaims.hasActiveRefundClaim(t.getReservationId());
        boolean nonFinancial = "GUEST".equals(t.getSource()) || t.getReservationId() == null
                || payments.paymentProvider(t.getReservationId()).map(p -> !"VNPAY".equals(p)).orElse(true);
        Instant deadline = event == null || event.getStartsAt() == null ? null : event.getStartsAt().minus(Duration.ofMinutes(cutoffMinutes));
        int remaining = Math.max(0, maxTransfers - t.getTransferCount());

        String reason = null;
        switch (t.getStatus()) {
            case RESERVED -> reason = TicketAvailability.NOT_ISSUED;
            case CANCELLED -> reason = TicketAvailability.CANCELLED;
            case VOID -> reason = TicketAvailability.VOIDED;
            case REFUNDED -> reason = TicketAvailability.REFUNDED;
            case TRANSFERRED -> reason = TicketAvailability.TRANSFERRED;
            case ISSUED -> {
                if (event != null && event.getStatus() == EventStatus.CANCELLED) {
                    reason = TicketAvailability.EVENT_CANCELLED;
                } else if (claim) {
                    reason = TicketAvailability.REFUND_IN_PROGRESS;
                }
            }
        }
        boolean displayQr = reason == null && t.getQrPayload() != null;
        boolean issued = t.getStatus() == TicketStatus.ISSUED;
        boolean used = issued && usage.hasAcceptedAdmission(t.getTicketId());
        boolean uncertain = issued && !used && !usage.usageEstablishable(List.of(t.getTicketId()));

        // Transfer: every server-side rule that does not need a lock (the mutation re-checks them all under locks).
        String transferBlock = reason;
        if (transferBlock == null && maxTransfers <= 0) transferBlock = TicketAvailability.TRANSFERS_DISABLED;
        if (transferBlock == null && t.getTransferCount() >= maxTransfers) transferBlock = TicketAvailability.TRANSFER_LIMIT;
        if (transferBlock == null && deadline != null && !now.isBefore(deadline)) transferBlock = TicketAvailability.TRANSFER_CLOSED;
        if (transferBlock == null && used) transferBlock = TicketAvailability.ALREADY_USED;
        if (transferBlock == null && uncertain) transferBlock = TicketAvailability.USAGE_UNCERTAIN;

        String voidBlock = TicketAvailability.EVENT_CANCELLED.equals(reason) ? null : reason;
        if (voidBlock == null && used) voidBlock = TicketAvailability.ALREADY_USED;
        if (voidBlock == null && uncertain) voidBlock = TicketAvailability.USAGE_UNCERTAIN;
        if (voidBlock == null && claim) voidBlock = TicketAvailability.REFUND_IN_PROGRESS;

        String headline = reason != null ? reason : (transferBlock != null ? transferBlock : null);
        return new TicketAvailability(displayQr, transferBlock == null, reason == null, voidBlock == null && issued,
                headline, deadline, remaining, claim, nonFinancial);
    }
}
