package com.ticketing.catalog.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SpringDataEventJpaRepository extends JpaRepository<EventEntity, Long>, JpaSpecificationExecutor<EventEntity> {

    Optional<EventEntity> findByEventId(UUID eventId);

    List<EventEntity> findByEventIdIn(java.util.Collection<UUID> eventIds);

    @Query("SELECT e FROM EventEntity e WHERE LOWER(e.organizerId) = :owner ORDER BY e.startsAt DESC, e.id DESC")
    List<EventEntity> findByOwnerOrdered(@Param("owner") String lowerOwner);

    /** Lifecycle mutation lock. Native so the PostgreSQL lock strength is exactly NO KEY UPDATE (JPA only offers UPDATE/SHARE). */
    @Query(value = "SELECT event_id FROM events WHERE event_id = :eventId FOR NO KEY UPDATE", nativeQuery = true)
    Optional<UUID> lockForLifecycle(@Param("eventId") UUID eventId);

    @Query(value = "SELECT event_id FROM events WHERE event_id = :eventId FOR SHARE", nativeQuery = true)
    Optional<UUID> lockShared(@Param("eventId") UUID eventId);
}
