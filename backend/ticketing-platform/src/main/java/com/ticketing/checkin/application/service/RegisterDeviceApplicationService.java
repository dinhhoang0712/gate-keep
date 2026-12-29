package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class RegisterDeviceApplicationService implements RegisterDeviceUseCase {

    private final DeviceRepositoryPort deviceRepositoryPort;
    private final ApiKeyHasher apiKeyHasher;
    private final AuditPort audit;

    @Override
    public RegisteredDevice registerDevice(RegisterDeviceCommand command) {
        String plaintextApiKey = apiKeyHasher.generate();
        CheckinDevice device = CheckinDevice.builder()
                .deviceId(UUID.randomUUID())
                .label(command.label())
                .eventId(command.eventId())
                .status(DeviceStatus.ACTIVE)
                .apiKeyHash(apiKeyHasher.hash(plaintextApiKey))
                .createdAt(Instant.now())
                .createdBy(command.createdBy())
                .build();
        CheckinDevice saved = deviceRepositoryPort.save(device);

        // AE-DEV-001: same transaction as the device row. The device key, its hash and the free-text label are never copied.
        audit.recordOnce(AuditIds.transition("DEVICE", saved.getDeviceId(), "REGISTERED"),
                AuditFact.success("DEVICE_REGISTERED", audit.currentActor(), "DEVICE", saved.getDeviceId()).scope(saved.getEventId())
                        .after("status", DeviceStatus.ACTIVE).build());
        log.info("Registered check-in device {} ({})", saved.getDeviceId(), saved.getLabel());
        return new RegisteredDevice(saved, plaintextApiKey);
    }
}
