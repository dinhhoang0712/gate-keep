package com.ticketing.checkin.application.port;

import com.ticketing.checkin.domain.model.OfflineAuthorityState;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence and locking for offline authority (BATCH-08). The gate and row locks follow the approved order G, L1, then the designation row. */
public interface OfflineAuthorityPort {

    record Designation(UUID designationId, UUID eventId, UUID deviceId, int epoch, OfflineAuthorityState state, String resolution,
                       Instant grantedAt, Instant activatedAt, Instant stateChangedAt) { }

    record Snapshot(UUID snapshotId, UUID designationId, int version, int deniedCount, String denyDigest, List<UUID> deniedTicketIds) { }

    /** False only for gate mode {@code off}: with it the event admission gate takes no lock, so no offline operation may rely on it. */
    boolean gateProvidesLocking();

    /** G exclusive, then the event row FOR SHARE (one statement order, same namespace/key as the catalog and scan paths). Returns the event status or empty when unknown. */
    Optional<String> lockEventForOfflineAuthority(UUID eventId);

    /** The device row FOR SHARE (L7); returns {@code [status, event_id]} or empty. */
    Optional<DeviceFacts> lockDevice(UUID deviceId);

    record DeviceFacts(String status, UUID eventId) { }

    boolean hasOpenDesignation(UUID eventId);

    int nextEpoch(UUID eventId);

    Designation insertGranted(UUID eventId, UUID deviceId, int epoch, String grantedBy, Instant now);

    /** Unlocked read, used only to learn the event id before the gate is taken. */
    Optional<Designation> find(UUID designationId);

    Optional<Designation> findForUpdate(UUID designationId);

    Designation updateState(UUID designationId, OfflineAuthorityState state, Instant now);

    Designation close(UUID designationId, String resolution, String evidenceKind, String evidenceRef, String closedBy, Instant now);

    /** Cuts the deny list for the event while the gate is held exclusively and stores it as the next version of the designation. */
    Snapshot createSnapshot(UUID designationId, UUID eventId, Instant now);

    Optional<Snapshot> latestSnapshot(UUID designationId);

    /** True when a closing synchronisation of this designation was fully acknowledged with no gaps (E1 precondition). */
    boolean hasCloseCandidateBatch(UUID designationId);

    record DesignationPage(List<Designation> content, long totalElements) { }

    /** Back-office list, newest first (granted_at DESC, designation_id DESC); filters are optional. */
    DesignationPage list(UUID eventId, OfflineAuthorityState state, int page, int size);

    /** Status of the designated device (ACTIVE / REVOKED), or empty. */
    Optional<String> deviceStatusOf(UUID designationId);
}
