package com.ticketing.checkin.web;

import com.ticketing.checkin.application.service.OfflineSyncService;
import com.ticketing.checkin.application.service.TrustBundleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Device-facing offline endpoints (Sync v2, lease, trust bundle). Public at the Spring Security layer exactly like {@code /api/checkin}: the
 * authentication is the {@code X-Device-Key} header, checked before anything is read. Contract: docs/qa/batch-08/sync-contract-v2-frozen.json.
 */
@RestController
@RequiredArgsConstructor
@Validated
public class OfflineSyncController {

    private static final String DEVICE_KEY_HEADER = "X-Device-Key";

    private final OfflineSyncService sync;
    private final TrustBundleService bundles;

    public record SyncItem(@NotNull UUID idempotencyKey, @Min(1) long seq, @NotNull String kind, @NotNull String localDecision,
                           @Size(max = 40) String localReason, @NotNull @Size(min = 1, max = 4096) String qrPayload, @NotNull Instant clientCheckinAt) { }

    public record SyncRequest(@NotNull UUID batchId, @NotNull UUID designationId, @Min(1) int authorityEpoch, boolean closing,
                              @NotEmpty @Size(max = 500) List<@Valid SyncItem> items) { }

    public record AuthorityRef(@NotNull UUID designationId, @Min(1) @Max(Integer.MAX_VALUE) int authorityEpoch) { }

    public record BundleResponse(String bundle, int snapshotVersion, Instant notAfter) { }

    @PostMapping("/api/checkin/offline/sync")
    public OfflineSyncService.Result sync(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey, @Valid @RequestBody SyncRequest r) {
        return sync.sync(new OfflineSyncService.Command(deviceKey, r.batchId(), r.designationId(), r.authorityEpoch(), r.closing(),
                r.items().stream().map(i -> new OfflineSyncService.Item(i.idempotencyKey(), i.seq(), i.kind(), i.localDecision(), i.localReason(), i.qrPayload(), i.clientCheckinAt())).toList()));
    }

    /** The device's own open authority, or {@code {"authority":null}}. */
    @PostMapping("/api/checkin/offline/authority")
    public java.util.Map<String, Object> authority(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey) {
        var a = new java.util.LinkedHashMap<String, Object>();
        a.put("authority", sync.currentAuthority(deviceKey).orElse(null));
        return a;
    }

    @PostMapping("/api/checkin/offline/lease")
    public OfflineSyncService.Lease lease(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey, @Valid @RequestBody AuthorityRef r) {
        return sync.lease(deviceKey, r.designationId(), r.authorityEpoch());
    }

    @PostMapping("/api/checkin/offline/bundle")
    public BundleResponse bundle(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey, @Valid @RequestBody AuthorityRef r) {
        var b = bundles.issue(deviceKey, r.designationId(), r.authorityEpoch());
        return new BundleResponse(b.jws(), b.snapshotVersion(), b.notAfter());
    }
}
