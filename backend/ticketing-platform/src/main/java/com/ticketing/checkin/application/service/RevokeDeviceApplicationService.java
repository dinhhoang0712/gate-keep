package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.RevokeDeviceCommand;
import com.ticketing.checkin.application.port.RevokeDeviceUseCase;
import com.ticketing.checkin.domain.exception.DeviceNotFoundException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Revoking a device is immediate and permanent in this system - there is no "reactivate," a lost
 * or compromised scanner gets a brand new device+key registered instead. Every subsequent
 * submission from the old key (including anything already queued offline on that device) is
 * rejected as {@code DEVICE_REVOKED} and logged, not silently dropped.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class RevokeDeviceApplicationService implements RevokeDeviceUseCase {

    private final DeviceRepositoryPort deviceRepositoryPort;

    private final java.time.Clock clock;
    private final AuditPort audit;

    @Override
    public CheckinDevice revokeDevice(RevokeDeviceCommand command) {
        DeviceRepositoryPort.RevocationOutcome outcome = deviceRepositoryPort.revoke(command.deviceId(), clock.instant(), command.actor(), command.actorUserId());
        CheckinDevice device = outcome.device();
        if (outcome.transitioned()) {
            // AE-DEV-002: same transaction as the ACTIVE -> REVOKED update, deterministic id. A repeated revoke is a no-op in the database
            // (transitioned=false) and records nothing, so the original actor and timestamp (V20/V21) stay the only revocation fact.
            audit.recordOnce(AuditIds.transition("DEVICE", device.getDeviceId(), "REVOKED"),
                    AuditFact.success("DEVICE_REVOKED", audit.currentActor(), "DEVICE", device.getDeviceId()).scope(device.getEventId())
                            .before("status", DeviceStatus.ACTIVE).after("status", DeviceStatus.REVOKED).build());
        }
        // revoked_by (V20) durably records the transition's actor; this log line stays as the operational trail.
        log.info("AUDIT device.revoke device={} actor={} previous={} result={} transitioned={} revokedAt={}", device.getDeviceId(),
                command.actor(), outcome.transitioned() ? "ACTIVE" : "REVOKED", device.getStatus(), outcome.transitioned(), device.getRevokedAt());
        return device;
    }
}
