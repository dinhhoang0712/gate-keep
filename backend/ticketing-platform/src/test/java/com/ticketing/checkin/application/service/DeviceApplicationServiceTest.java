package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.port.RevokeDeviceCommand;
import com.ticketing.checkin.domain.exception.DeviceNotFoundException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceApplicationServiceTest {

    @Mock
    private DeviceRepositoryPort deviceRepositoryPort;
    @Mock
    private ApiKeyHasher apiKeyHasher;

    @Test
    void registerDeviceHashesTheGeneratedKeyAndReturnsTheRawKeyOnlyOnce() {
        RegisterDeviceApplicationService service = new RegisterDeviceApplicationService(deviceRepositoryPort, apiKeyHasher, new com.ticketing.support.RecordingAuditPort());
        when(apiKeyHasher.generate()).thenReturn("raw-key");
        when(apiKeyHasher.hash("raw-key")).thenReturn("hashed-key");
        when(deviceRepositoryPort.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDevice registered = service.registerDevice(new RegisterDeviceCommand("Gate A", null));

        assertThat(registered.plaintextApiKey()).isEqualTo("raw-key");
        assertThat(registered.device().getApiKeyHash()).isEqualTo("hashed-key");
        assertThat(registered.device().getStatus()).isEqualTo(DeviceStatus.ACTIVE);

        ArgumentCaptor<CheckinDevice> captor = ArgumentCaptor.forClass(CheckinDevice.class);
        verify(deviceRepositoryPort).save(captor.capture());
        assertThat(captor.getValue().getApiKeyHash()).isEqualTo("hashed-key");
    }

    private static final java.time.Clock CLOCK = java.time.Clock.fixed(java.time.Instant.parse("2026-12-13T10:00:00Z"), java.time.ZoneOffset.UTC);

    @Test
    void revokeDeviceDelegatesToTheAtomicTransitionAndReturnsTheRevokedDevice() {
        RevokeDeviceApplicationService service = new RevokeDeviceApplicationService(deviceRepositoryPort, CLOCK, new com.ticketing.support.RecordingAuditPort());
        UUID deviceId = UUID.randomUUID();
        CheckinDevice revoked = CheckinDevice.builder().deviceId(deviceId).status(DeviceStatus.REVOKED).revokedAt(CLOCK.instant()).build();
        when(deviceRepositoryPort.revoke(deviceId, CLOCK.instant(), "admin@example.test", null)).thenReturn(new DeviceRepositoryPort.RevocationOutcome(revoked, true));

        CheckinDevice result = service.revokeDevice(new RevokeDeviceCommand(deviceId, "admin@example.test"));

        assertThat(result.getStatus()).isEqualTo(DeviceStatus.REVOKED);
        assertThat(result.getRevokedAt()).isEqualTo(CLOCK.instant());
        verify(deviceRepositoryPort, org.mockito.Mockito.never()).save(any()); // no full-entity save anywhere on the revoke path
    }

    @Test
    void aRepeatedRevokeKeepsTheOriginalRevocationFacts() {
        RevokeDeviceApplicationService service = new RevokeDeviceApplicationService(deviceRepositoryPort, CLOCK, new com.ticketing.support.RecordingAuditPort());
        UUID deviceId = UUID.randomUUID();
        java.time.Instant original = java.time.Instant.parse("2026-12-01T00:00:00Z");
        CheckinDevice revoked = CheckinDevice.builder().deviceId(deviceId).status(DeviceStatus.REVOKED).revokedAt(original).build();
        when(deviceRepositoryPort.revoke(any(), any(), any(), any())).thenReturn(new DeviceRepositoryPort.RevocationOutcome(revoked, false));

        assertThat(service.revokeDevice(new RevokeDeviceCommand(deviceId, "admin@example.test")).getRevokedAt()).isEqualTo(original);
    }

    @Test
    void revokeDeviceThrowsWhenDeviceDoesNotExist() {
        RevokeDeviceApplicationService service = new RevokeDeviceApplicationService(deviceRepositoryPort, CLOCK, new com.ticketing.support.RecordingAuditPort());
        UUID deviceId = UUID.randomUUID();
        when(deviceRepositoryPort.revoke(any(), any(), any(), any())).thenThrow(new DeviceNotFoundException(deviceId));

        assertThatThrownBy(() -> service.revokeDevice(new RevokeDeviceCommand(deviceId, "x")))
                .isInstanceOf(DeviceNotFoundException.class);
    }
}
