package com.ticketing.checkin.web;

import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.ListCheckinRecordsUseCase;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import com.ticketing.shared.web.ManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Admission history (BATCH-07, F7-10). Manager route: ADMIN or the ORGANIZER of that event (ManagementAccess; not-yours = 404).
 * Device routes authenticate with {@code X-Device-Key} like the scan endpoint and only ever expose that device's own context.
 */
@RestController
@RequiredArgsConstructor
public class CheckinHistoryController {

    private static final String DEVICE_KEY_HEADER = "X-Device-Key";

    private final ListCheckinRecordsUseCase history;
    private final ManagementAccess access;
    private final DeviceRepositoryPort deviceRepositoryPort;
    private final ApiKeyHasher apiKeyHasher;

    @GetMapping("/api/checkin/events/{eventId}/records")
    public ListCheckinRecordsUseCase.Page records(@PathVariable UUID eventId,
                                                  @RequestParam(required = false) String outcome,
                                                  @RequestParam(required = false) UUID deviceId,
                                                  @RequestParam(required = false) Instant from,
                                                  @RequestParam(required = false) Instant to,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size,
                                                  @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        return history.listForEvent(eventId, outcome, deviceId, from, to, page, size);
    }

    /** Scanner setup: verifies the device credential and describes its authorised scope. Never echoes the key. */
    @GetMapping("/api/checkin/device/session")
    public ResponseEntity<?> session(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String key) {
        return activeDevice(key).<ResponseEntity<?>>map(id -> history.sessionFor(id)
                        .<ResponseEntity<?>>map(ResponseEntity::ok).orElseGet(() -> unauthorized()))
                .orElseGet(CheckinHistoryController::unauthorized);
    }

    @GetMapping("/api/checkin/device/records")
    public ResponseEntity<?> deviceRecords(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String key,
                                           @RequestParam(defaultValue = "20") int limit) {
        return activeDevice(key).<ResponseEntity<?>>map(id -> ResponseEntity.ok(history.recentForDevice(id, limit)))
                .orElseGet(CheckinHistoryController::unauthorized);
    }

    private java.util.Optional<UUID> activeDevice(String key) {
        if (key == null || key.isBlank()) {
            return java.util.Optional.empty();
        }
        return deviceRepositoryPort.findByApiKeyHash(apiKeyHasher.hash(key))
                .filter(d -> d.getStatus() == com.ticketing.checkin.domain.model.DeviceStatus.ACTIVE)
                .map(com.ticketing.checkin.domain.model.CheckinDevice::getDeviceId);
    }

    private static ResponseEntity<?> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("status", 401, "code", "DEVICE_NOT_AUTHORIZED",
                "message", "Device key is missing, unknown or revoked"));
    }
}
