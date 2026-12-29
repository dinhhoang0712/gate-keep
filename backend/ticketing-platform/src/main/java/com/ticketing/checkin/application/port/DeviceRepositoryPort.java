package com.ticketing.checkin.application.port;

import com.ticketing.checkin.domain.model.CheckinDevice;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeviceRepositoryPort {
    CheckinDevice save(CheckinDevice device);

    Optional<CheckinDevice> findByDeviceId(UUID deviceId);

    Optional<CheckinDevice> findByApiKeyHash(String apiKeyHash);

    List<CheckinDevice> findAll();

    List<CheckinDevice> findByEventId(UUID eventId);

    /**
     * Narrow, monotonic, throttled activity update: writes {@code last_seen_at} only (never status, revoked_at, event, hash or
     * owner), so a concurrent revocation can never be overwritten. Autocommit, taken outside any admission lock.
     */
    void touchLastSeen(UUID deviceId, java.time.Instant seenAt, java.time.Duration minInterval);

    /**
     * Atomic ACTIVE -> REVOKED (single {@code UPDATE ... WHERE status='ACTIVE'}); it takes the row's exclusive lock, which waits
     * for in-flight admissions holding the shared L7 lock. Returns the current row; {@code transitioned} tells whether this call
     * performed the transition (a retry returns the original revoked_at and revoked_by untouched; {@code actor} is recorded only by the transition).
     */
    RevocationOutcome revoke(UUID deviceId, java.time.Instant at, String actor, UUID actorUserId);

    record RevocationOutcome(CheckinDevice device, boolean transitioned) {
    }
}
