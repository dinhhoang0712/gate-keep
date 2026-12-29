package com.ticketing.checkin.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence for Sync v2 observations, batch identities and the lease (BATCH-08). */
public interface OfflineSyncPort {

    record Observation(UUID idempotencyKey, UUID deviceId, long seq, String fingerprint, String outcome, Long checkinRecordId) { }

    record NewObservation(UUID idempotencyKey, UUID designationId, UUID deviceId, UUID eventId, int epoch, long seq, String kind,
                          String localDecision, String localReason, String fingerprint, UUID ticketId, Instant clientCheckinAt,
                          Instant serverReceivedAt, UUID batchId, String outcome, Long checkinRecordId, String reconciliationStatus, String recoveredBy) { }

    /** Records the batch identity; returns the digest already stored when the batch id was seen before (equal or not). */
    String registerBatch(UUID batchId, UUID designationId, UUID deviceId, String digest, int count, boolean closing, Instant now);

    Optional<Observation> findByKey(UUID idempotencyKey);

    Optional<Observation> findBySeq(UUID designationId, long seq);

    /** Inserts the observation; false when the key was concurrently stored (caller re-reads). */
    boolean insert(NewObservation observation);

    /** All stored sequence numbers of the designation, ascending (watermark and gaps are derived from them). */
    List<Long> seqs(UUID designationId);

    /** Sets last contact and, when {@code leaseNotAfter} is non-null, the lease end (never moving it backwards). Returns the stored lease end. */
    Optional<Instant> touch(UUID designationId, Instant now, Instant leaseNotAfter);

    Optional<Instant> leaseNotAfter(UUID designationId);

    /** Plain read of the event status, no lock (informational for the lease). */
    Optional<String> eventStatus(UUID eventId);

    record OpenAuthority(UUID designationId, UUID eventId, int epoch, String state) { }

    /** The device's single non-CLOSED designation, if any (the partial unique index guarantees at most one). */
    Optional<OpenAuthority> openAuthorityOfDevice(UUID deviceId);

    void markCloseCandidate(UUID batchId);

    record ReviewRow(UUID idempotencyKey, long seq, String kind, String localDecision, String outcome, String reconciliationStatus, Instant clientCheckinAt) { }

    /** Observations that need a human decision (anything but NONE), oldest sequence first. */
    List<ReviewRow> reviewRows(UUID designationId);
}
