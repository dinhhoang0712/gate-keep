package com.ticketing.checkin.web;

import com.ticketing.checkin.application.port.OfflineAuthorityPort.Designation;
import com.ticketing.checkin.application.port.OfflineAuthorityPort.Snapshot;
import com.ticketing.checkin.application.service.OfflineAuthorityService;
import com.ticketing.checkin.application.service.TrustBundleService;
import com.ticketing.shared.web.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** Back-office offline authority lifecycle. ROLE_ADMIN only (SecurityConfig): designating an offline scanner is a platform-level decision in this release. */
@RestController
@RequestMapping("/api/checkin/offline/designations")
@RequiredArgsConstructor
public class OfflineAuthorityController {

    private final OfflineAuthorityService service;
    private final TrustBundleService bundles;
    private final com.ticketing.checkin.application.service.OfflineSyncService sync;

    public record DesignateRequest(@NotNull UUID eventId, @NotNull UUID deviceId) { }

    public record CloseRequest(@NotBlank String evidenceKind, @NotBlank @Size(max = 200) String evidenceRef) { }

    public record SnapshotResponse(UUID snapshotId, int version, int deniedCount, String denyDigest) {
        static SnapshotResponse of(Snapshot s) { return new SnapshotResponse(s.snapshotId(), s.version(), s.deniedCount(), s.denyDigest()); }
    }

    public record DesignationPageResponse(java.util.List<Designation> content, int page, int size, long totalElements, int totalPages, boolean first, boolean last) { }

    /** ADMIN only: paged designations, newest first. Same Designation shape as the lifecycle responses (no key material). */
    @org.springframework.web.bind.annotation.GetMapping
    public DesignationPageResponse list(@org.springframework.web.bind.annotation.RequestParam(required = false) UUID eventId,
                                        @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
                                        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
                                        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1) {
            throw new com.ticketing.checkin.domain.exception.OfflineAuthorityException(
                    com.ticketing.checkin.domain.exception.OfflineAuthorityException.INVALID_REQUEST, "page must not be negative and size must be at least 1");
        }
        com.ticketing.checkin.domain.model.OfflineAuthorityState state = null;
        if (status != null && !status.isBlank()) {
            try {
                state = com.ticketing.checkin.domain.model.OfflineAuthorityState.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new com.ticketing.checkin.domain.exception.OfflineAuthorityException(
                        com.ticketing.checkin.domain.exception.OfflineAuthorityException.INVALID_REQUEST, "Unknown status");
            }
        }
        int s = Math.min(size, 100);
        var result = service.list(eventId, state, page, s);
        int pages = (int) Math.min(Integer.MAX_VALUE, (result.totalElements() + s - 1) / s);
        return new DesignationPageResponse(result.content(), page, s, result.totalElements(), pages, page == 0, page + 1 >= pages);
    }

    @PostMapping
    public ResponseEntity<Designation> designate(@Valid @RequestBody DesignateRequest r, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.designate(r.eventId(), r.deviceId(), AuthenticatedUser.email(jwt)));
    }

    /** Activates and cuts the first snapshot; the response carries the verification key the device must pin (empty when no bundle key is configured). */
    @PostMapping("/{id}/activate")
    public Map<String, Object> activate(@PathVariable UUID id) {
        var snapshot = service.activate(id);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("snapshot", SnapshotResponse.of(snapshot));
        try {
            out.put("pinnedBundleKeys", bundles.pinnedVerificationKeys());
        } catch (com.ticketing.checkin.domain.exception.OfflineSyncException e) {
            out.put("pinnedBundleKeys", null);
        }
        return out;
    }

    /** Provisioning channel for the keys a device pins (ADMIN only). The operator verifies each fingerprint out of band before entering the key on the device. */
    @org.springframework.web.bind.annotation.GetMapping("/bundle-keys")
    public java.util.List<TrustBundleService.PinnedKey> bundleKeys() {
        return bundles.pinnedVerificationKeys();
    }

    @PostMapping("/{id}/snapshot")
    public SnapshotResponse refresh(@PathVariable UUID id) {
        return SnapshotResponse.of(service.refreshSnapshot(id));
    }

    @PostMapping("/{id}/revoke")
    public Designation revoke(@PathVariable UUID id) {
        return service.revoke(id);
    }

    @PostMapping("/{id}/expire")
    public Designation expire(@PathVariable UUID id) {
        return service.expire(id);
    }

    @PostMapping("/{id}/close")
    public Designation close(@PathVariable UUID id, @Valid @RequestBody CloseRequest r, @AuthenticationPrincipal Jwt jwt) {
        return service.close(id, r.evidenceKind(), r.evidenceRef(), AuthenticatedUser.email(jwt));
    }

    public record RecoveryItem(@NotNull UUID idempotencyKey, @jakarta.validation.constraints.Min(1) long seq, @NotNull String kind, @NotNull String localDecision,
                               @Size(max = 40) String localReason, @NotNull @Size(min = 1, max = 4096) String qrPayload, @NotNull java.time.Instant clientCheckinAt) { }

    public record RecoveryRequest(@NotNull @jakarta.validation.constraints.NotEmpty @Size(max = 500) java.util.List<@Valid RecoveryItem> items) { }

    /** Queue exported from a REVOKED device. Stored for review only; never an admission and never reconciles the authority by itself. */
    @PostMapping("/{id}/recovery-import")
    public com.ticketing.checkin.application.service.OfflineSyncService.Result recover(@PathVariable UUID id, @Valid @RequestBody RecoveryRequest r, @AuthenticationPrincipal Jwt jwt) {
        return sync.recoverFromRevokedDevice(id, r.items().stream().map(i -> new com.ticketing.checkin.application.service.OfflineSyncService.Item(
                i.idempotencyKey(), i.seq(), i.kind(), i.localDecision(), i.localReason(), i.qrPayload(), i.clientCheckinAt())).toList(), AuthenticatedUser.email(jwt));
    }

    @org.springframework.web.bind.annotation.GetMapping("/{id}/review")
    public java.util.List<com.ticketing.checkin.application.port.OfflineSyncPort.ReviewRow> review(@PathVariable UUID id) {
        return sync.reviewRows(id);
    }
}
