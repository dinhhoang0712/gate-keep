package com.ticketing.catalog.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTicketJpaRepository extends JpaRepository<TicketEntity, Long> {
    Optional<TicketEntity> findByTicketId(UUID ticketId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TicketEntity t WHERE t.ticketId = :ticketId")
    Optional<TicketEntity> findByTicketIdForUpdate(@Param("ticketId") UUID ticketId);

    Page<TicketEntity> findByEventId(UUID eventId, Pageable pageable);

    List<TicketEntity> findByReservationId(UUID reservationId);

    @Query(value = "SELECT id FROM tickets WHERE reservation_id = :reservationId ORDER BY id LIMIT 1 FOR UPDATE",
            nativeQuery = true)
    Optional<Long> lockReservation(@Param("reservationId") UUID reservationId);

    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM tickets WHERE reservation_id = :reservationId)
               AND NOT EXISTS (SELECT 1 FROM tickets WHERE reservation_id = :reservationId
                               AND (owner_email IS NULL OR lower(owner_email) <> lower(:ownerEmail)))
            """, nativeQuery = true)
    boolean isReservationOwnedBy(@Param("reservationId") UUID reservationId, @Param("ownerEmail") String ownerEmail);

    boolean existsByReservationIdAndStatus(UUID reservationId, String status);

    boolean existsByEventId(UUID eventId);

    @Query(value = "SELECT event_id FROM tickets WHERE reservation_id = :reservationId ORDER BY id LIMIT 1", nativeQuery = true)
    Optional<UUID> findEventIdByReservationId(@Param("reservationId") UUID reservationId);

    @Query("SELECT t.eventId FROM TicketEntity t WHERE t.ticketId = :ticketId")
    Optional<UUID> findEventIdByTicketId(@Param("ticketId") UUID ticketId);

    @Query("SELECT t.reservationId FROM TicketEntity t WHERE t.ticketId = :ticketId")
    Optional<UUID> findReservationIdByTicketId(@Param("ticketId") UUID ticketId);

    /** Physical tickets in the given status for a normalized owner; matches idx_tickets_reserved_owner (lower(owner_email)). */
    @Query("SELECT COUNT(t) FROM TicketEntity t WHERE lower(t.ownerEmail) = :ownerEmail AND t.status = :status")
    long countByNormalizedOwnerAndStatus(@Param("ownerEmail") String ownerEmail, @Param("status") String status);

    Page<TicketEntity> findByOwnerEmailIgnoreCase(String ownerEmail, Pageable pageable);

    long countByEventIdAndStatus(UUID eventId, String status);

    List<TicketEntity> findByStatusAndReservationExpiresAtBefore(String status, Instant before);
}
