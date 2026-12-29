package com.ticketing.checkin.application.port;

import com.ticketing.checkin.domain.model.CheckinRecord;

import java.util.List;

public interface SubmitCheckinUseCase {
    /** Throws {@link com.ticketing.checkin.domain.exception.CheckinRequestConflictException} only for a request-identity conflict (HTTP 409).
     * Never throws for a business outcome (invalid signature, duplicate, voided, bad device,
     * ...) - every one of those is a normal {@link CheckinRecord} result, not an exception. */
    CheckinRecord submitCheckin(SubmitCheckinCommand command);

    /** Each item is resolved independently (its own outcome, its own persisted record) so one bad
     * item in a batch can never affect another - see the submission-flush offline queue this
     * exists for. */
    List<BatchItemResult> submitCheckinBatch(List<SubmitCheckinCommand> commands);

    /** One batch item: a record, or a per-item protocol error ({@code CHECKIN_REQUEST_CONFLICT}, {@code TEMPORARY_FAILURE}). */
    record BatchItemResult(CheckinRecord record, java.util.UUID idempotencyKey, String error) {
        public static BatchItemResult of(CheckinRecord record) { return new BatchItemResult(record, record.getIdempotencyKey(), null); }
        public static BatchItemResult error(java.util.UUID key, String error) { return new BatchItemResult(null, key, error); }
    }
}
