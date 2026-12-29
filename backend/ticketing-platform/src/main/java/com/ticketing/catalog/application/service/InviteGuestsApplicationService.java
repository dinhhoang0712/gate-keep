package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.QrPayloadSignerPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.domain.event.TicketIssuedEvent;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketQrClaims;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class InviteGuestsApplicationService implements InviteGuestsUseCase {

    static final int MAX_GUESTS_PER_CALL = 200;

    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final TicketRepositoryPort ticketRepositoryPort;
    private final com.ticketing.catalog.application.port.WaitlistRepositoryPort waitlistRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final QrPayloadSignerPort qrPayloadSignerPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final java.time.Clock clock;
    private final AuditPort audit;
    private final com.ticketing.catalog.application.port.GuestInviteRequestPort inviteRequests;

    @Override
    public List<Ticket> inviteGuests(InviteGuestsCommand command) {
        if (command.guests() == null || command.guests().isEmpty()) {
            throw new InvalidEventChangeException("The guest list is empty");
        }
        if (command.guests().size() > MAX_GUESTS_PER_CALL) {
            throw new InvalidEventChangeException("At most " + MAX_GUESTS_PER_CALL + " guests per request");
        }
        Set<String> seen = new HashSet<>();
        for (Guest g : command.guests()) {
            String email = g.email() == null ? "" : g.email().trim().toLowerCase(Locale.ROOT);
            if (!email.contains("@") || email.length() > 255) {
                throw new InvalidEventChangeException("Invalid guest email: " + g.email());
            }
            if (!seen.add(email)) {
                throw new InvalidEventChangeException("Guest listed twice: " + email);
            }
        }

        // L1 FOR SHARE first: guest issuance is an admission right and must not race a cancellation.
        var event = eventRepositoryPort.lockShared(command.eventId()).orElseThrow(() -> new EventNotFoundException(command.eventId()));
        if (event.getStatus() == EventStatus.CANCELLED || !event.isTimeEligible(clock.instant())) {
            throw new EventNotOpenException(event.getEventId());
        }
        String key = command.idempotencyKey();
        if (key != null) {
            // Claimed before the ticket-type lock: a concurrent retry waits here for the first request to commit, then replays it.
            var claim = inviteRequests.claim(command.eventId(), key, fingerprint(command), command.invitedBy());
            if (claim.outcome() == com.ticketing.catalog.application.port.GuestInviteRequestPort.Outcome.CONFLICT) {
                throw new InvalidEventChangeException("Idempotency-Key was already used with a different guest request");
            }
            if (claim.outcome() == com.ticketing.catalog.application.port.GuestInviteRequestPort.Outcome.REPLAY) {
                log.info("Guest invitation replay for event {} (idempotency key reused)", command.eventId());
                return claim.ticketIds().stream().map(id -> ticketRepositoryPort.findByTicketId(id).orElseThrow()).toList();
            }
        }
        TicketType type = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(command.ticketTypeId())
                .filter(t -> t.getEventId().equals(command.eventId())) // another event's type looks missing
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));
        int n = command.guests().size();
        if (!type.hasRemainingQuota(n)) {
            throw new TicketTypeSoldOutException(type.getTicketTypeId(), n,
                    type.getQuota() - type.getIssuedCount() - type.getReservedCount());
        }
        // AC-GST-01-05: quota that is free belongs first to the people already waiting for it (same rule as a public
        // reservation). All-or-none: nothing has been written yet, so a refusal leaves quota and tickets untouched.
        int remaining = type.getQuota() - type.getIssuedCount() - type.getReservedCount();
        long waiting = waitlistRepositoryPort.sumWaitingQuantityFitting(type.getTicketTypeId(), remaining / type.getBundleSize())
                * type.getBundleSize();
        if (waiting > 0 && remaining - waiting < n) {
            throw new TicketTypeSoldOutException(type.getTicketTypeId(), n, (int) Math.max(0, remaining - waiting));
        }

        Instant now = clock.instant();
        List<Ticket> issued = new ArrayList<>(n);
        for (Guest guest : command.guests()) {
            String email = guest.email().trim().toLowerCase(Locale.ROOT);
            UUID id = UUID.randomUUID();
            String qr = qrPayloadSignerPort.sign(new TicketQrClaims(id, type.getEventId(), type.getTicketTypeId(),
                    type.getValidFrom().getEpochSecond(), type.getValidUntil().getEpochSecond(), now.getEpochSecond(), type.getMaxEntries()));
            Ticket ticket = ticketRepositoryPort.save(Ticket.builder()
                    .ticketId(id).ticketTypeId(type.getTicketTypeId()).eventId(type.getEventId())
                    .ownerEmail(email).holderName(guest.name()).holderEmail(email)
                    .status(TicketStatus.ISSUED).statusReason("guest invited by " + command.invitedBy())
                    .issuedAt(now).validFrom(type.getValidFrom()).validUntil(type.getValidUntil())
                    .qrPayload(qr).createdAt(now).source("GUEST").maxEntries(type.getMaxEntries()).priceCents(0)
                    .build());
            outboxEventPublisherPort.publish(id.toString(), "ticket-issued", "ticket-issued",
                    new TicketIssuedEvent(UUID.randomUUID(), id, ticket.getEventId(), ticket.getTicketTypeId(),
                            guest.name(), email, qr, ticket.getValidFrom(), ticket.getValidUntil(), now));
            issued.add(ticket);
        }
        type.setIssuedCount(type.getIssuedCount() + n);
        ticketTypeRepositoryPort.save(type);
        // AE-CAT-004 / AE-TKT-001, same transaction, last statements. Guest names and e-mail addresses are never copied into the events.
        var actor = audit.currentActor();
        audit.record(AuditFact.success("GUESTS_INVITED", actor, "EVENT", command.eventId()).scope(command.eventId())
                .after("guest_count", n).metadata("ticket_type_id", type.getTicketTypeId()).build());
        for (Ticket t : issued) {
            audit.recordOnce(AuditIds.transition("TICKET", t.getTicketId(), "ISSUED"),
                    AuditFact.success("TICKET_ISSUED", actor, "TICKET", t.getTicketId()).scope(t.getEventId())
                            .after("status", TicketStatus.ISSUED, "source", t.getSource()).metadata("ticket_type_id", t.getTicketTypeId()).build());
        }
        if (key != null) {
            inviteRequests.complete(command.eventId(), key, issued.stream().map(Ticket::getTicketId).toList());
        }
        log.info("{} invited {} guest(s) to event {} ({})", command.invitedBy(), n, command.eventId(), type.getName());
        return issued;
    }

    /** Same ticket type + same set of (name, e-mail) pairs, order-insensitive. Used only to detect key reuse with a different body. */
    static String fingerprint(InviteGuestsCommand c) {
        var lines = c.guests().stream().map(g -> g.name() + "\u0000" + g.email().trim().toLowerCase(Locale.ROOT)).sorted().toList();
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((c.ticketTypeId() + "\n" + String.join("\n", lines)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
