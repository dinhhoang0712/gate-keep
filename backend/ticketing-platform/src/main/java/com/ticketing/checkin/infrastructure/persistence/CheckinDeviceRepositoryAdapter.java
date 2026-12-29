package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.DeviceStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CheckinDeviceRepositoryAdapter implements DeviceRepositoryPort {

    private final SpringDataCheckinDeviceJpaRepository jpaRepository;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Override
    public CheckinDevice save(CheckinDevice device) {
        return toDomain(jpaRepository.save(toEntity(device)));
    }

    @Override
    public Optional<CheckinDevice> findByDeviceId(UUID deviceId) {
        return jpaRepository.findByDeviceId(deviceId).map(CheckinDeviceRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<CheckinDevice> findByApiKeyHash(String apiKeyHash) {
        return jpaRepository.findByApiKeyHash(apiKeyHash).map(CheckinDeviceRepositoryAdapter::toDomain);
    }

    @Override
    public List<CheckinDevice> findAll() {
        return jpaRepository.findAll().stream().map(CheckinDeviceRepositoryAdapter::toDomain).toList();
    }

    @Override
    public List<CheckinDevice> findByEventId(UUID eventId) {
        return jpaRepository.findByEventIdOrderByCreatedAtDesc(eventId).stream().map(CheckinDeviceRepositoryAdapter::toDomain).toList();
    }

    /** {@code @Transactional}: JDBC must share the request's connection (open-in-view pins one); a second one starves the pool under load. */
    @Override
    @Transactional
    public void touchLastSeen(UUID deviceId, java.time.Instant seenAt, java.time.Duration minInterval) {
        java.sql.Timestamp now = java.sql.Timestamp.from(seenAt);
        java.sql.Timestamp threshold = java.sql.Timestamp.from(seenAt.minus(minInterval));
        jdbc.update("UPDATE checkin_devices SET last_seen_at = ? WHERE device_id = ? AND (last_seen_at IS NULL OR last_seen_at < ?)",
                now, deviceId, threshold);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public RevocationOutcome revoke(UUID deviceId, java.time.Instant at, String actor, UUID actorUserId) {
        int changed = jdbc.update("UPDATE checkin_devices SET status = 'REVOKED', revoked_at = ?, revoked_by = ?, revoked_by_user_id = ? WHERE device_id = ? AND status = 'ACTIVE'",
                java.sql.Timestamp.from(at), actor, actorUserId, deviceId);
        CheckinDevice device = jdbc.query("SELECT * FROM checkin_devices WHERE device_id = ?", (rs, i) -> CheckinDevice.builder()
                        .id(rs.getLong("id")).deviceId(rs.getObject("device_id", UUID.class)).label(rs.getString("label"))
                        .eventId(rs.getObject("event_id", UUID.class)).status(DeviceStatus.valueOf(rs.getString("status")))
                        .apiKeyHash(rs.getString("api_key_hash")).createdAt(rs.getTimestamp("created_at").toInstant())
                        .revokedAt(rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant())
                        .lastSeenAt(rs.getTimestamp("last_seen_at") == null ? null : rs.getTimestamp("last_seen_at").toInstant())
                        .createdBy(rs.getString("created_by")).revokedBy(rs.getString("revoked_by")).revokedByUserId(rs.getObject("revoked_by_user_id", UUID.class)).build(), deviceId)
                .stream().findFirst().orElseThrow(() -> new com.ticketing.checkin.domain.exception.DeviceNotFoundException(deviceId));
        return new RevocationOutcome(device, changed == 1);
    }

    private static CheckinDeviceEntity toEntity(CheckinDevice device) {
        return CheckinDeviceEntity.builder()
                .id(device.getId())
                .deviceId(device.getDeviceId())
                .label(device.getLabel())
                .eventId(device.getEventId())
                .status(device.getStatus().name())
                .apiKeyHash(device.getApiKeyHash())
                .createdAt(device.getCreatedAt())
                .revokedAt(device.getRevokedAt())
                .revokedBy(device.getRevokedBy())
                .revokedByUserId(device.getRevokedByUserId())
                .lastSeenAt(device.getLastSeenAt())
                .createdBy(device.getCreatedBy())
                .build();
    }

    private static CheckinDevice toDomain(CheckinDeviceEntity entity) {
        return CheckinDevice.builder()
                .id(entity.getId())
                .deviceId(entity.getDeviceId())
                .label(entity.getLabel())
                .eventId(entity.getEventId())
                .status(DeviceStatus.valueOf(entity.getStatus()))
                .apiKeyHash(entity.getApiKeyHash())
                .createdAt(entity.getCreatedAt())
                .revokedAt(entity.getRevokedAt())
                .revokedBy(entity.getRevokedBy())
                .revokedByUserId(entity.getRevokedByUserId())
                .lastSeenAt(entity.getLastSeenAt())
                .createdBy(entity.getCreatedBy())
                .build();
    }
}
