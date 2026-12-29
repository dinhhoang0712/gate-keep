package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TicketRepositoryPort {
    Ticket save(Ticket ticket);

    /** Saves and flushes immediately so a following statement in the same transaction sees the new row state (transfer
     * must retire the old ISSUED ticket before the replacement is inserted: one usable ticket per lineage). */
    Ticket saveAndFlush(Ticket ticket);

    Optional<Ticket> findByTicketId(UUID ticketId);

    /** Row-locks the ticket for the rest of the transaction (transfer serialises on this). */
    Optional<Ticket> findByTicketIdForUpdate(UUID ticketId);

    Page<Ticket> findByEventId(UUID eventId, Pageable pageable);

    /** Every ticket created by one reserve call shares this id - used to resolve them together
     * when a payment outcome arrives. */
    List<Ticket> findByReservationId(UUID reservationId);

    /** Lock the reservation's first ticket until the surrounding transaction ends. */
    void lockReservation(UUID reservationId);

    /**
     * True when the reservation has tickets and every one belongs to {@code ownerEmail}. Scalar query: no Ticket entity
     * enters the persistence context, so a later lockReservation + findByReservationId reads fresh state, never a stale copy.
     */
    boolean isReservationOwnedBy(UUID reservationId, String ownerEmail);

    boolean hasReservedTickets(UUID reservationId);

    Optional<UUID> findReservationIdByTicketId(UUID ticketId);

    /** Scalar lookup (no entity enters the persistence context). */
    Optional<UUID> findEventIdByTicketId(UUID ticketId);

    /** Historical commitment: any ticket of this event in ANY status (tickets are never deleted). */
    boolean existsByEventId(UUID eventId);

    /** Unlocked lookup of the reservation's event, used only to take the event lock BEFORE the reservation lock. */
    Optional<UUID> findEventIdByReservationId(UUID reservationId);

    /** RESERVED tickets whose reservation window lapsed before {@code before} - see
     * {@code ExpireReservationsJob}. */
    List<Ticket> findExpiredReservations(Instant before);

    /** Tickets currently RESERVED by this buyer account (case-insensitive) - the abuse cap's input. */
    long countActiveReservationsByOwner(String ownerEmail);

    long countByEventIdAndStatus(UUID eventId, TicketStatus status);

    /** A buyer's own tickets; the caller supplies the sort (newest first for "my tickets"). */
    Page<Ticket> findByOwner(String ownerEmail, Pageable pageable);
}
