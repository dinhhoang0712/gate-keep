package com.ticketing.checkin.application.port;

import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;

import java.util.Optional;
import java.util.UUID;

public interface CheckinRecordRepositoryPort {

    /** The record that owns this request identity among authenticated outcomes (excludes DEVICE_NOT_FOUND/DEVICE_REVOKED rows). */
    Optional<CheckinRecord> findAuthenticatedByIdempotencyKey(UUID idempotencyKey);

    /**
     * Race-safe insert of any non-ACCEPTED outcome ({@code ON CONFLICT DO NOTHING}).
     *
     * @return true if the row was inserted; false if an authenticated record already owns the request identity
     */
    boolean insert(CheckinRecord record);

    /**
     * Authoritative admission step, one transaction. Lock order: event admission gate (shared) -> event row FOR SHARE (L1) ->
     * per-ticket advisory lock (L6) -> device row FOR SHARE (L7). Within the locks it re-validates the device, the event
     * status, the signed ticket, the exact [validFrom, validUntil) window, the ticket allow-list (ISSUED only), void/refund
     * holds and the entry count, then inserts the next ACCEPTED entry. A cancellation or revocation that committed earlier
     * is seen; one that arrives later waits for this transaction and leaves the accepted record untouched.
     * The unique index on {@code (ticket_id, entry_no) WHERE outcome='ACCEPTED'} backstops the logic.
     */
    AcceptResult tryAccept(AdmissionRequest request);

    long countByEventIdAndOutcome(UUID eventId, CheckinOutcome outcome);
}
