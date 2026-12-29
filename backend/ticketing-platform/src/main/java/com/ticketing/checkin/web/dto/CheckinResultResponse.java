package com.ticketing.checkin.web.dto;

import com.ticketing.checkin.domain.model.CheckinRecord;

import java.time.Instant;
import java.util.UUID;

public record CheckinResultResponse(UUID ticketId, String outcome, String detail, Instant serverReceivedAt, Integer entryNo,
                                    UUID idempotencyKey, String eventName, String holderName, String ticketTypeName,
                                    Instant firstCheckinAt, String error) {
    public static CheckinResultResponse from(CheckinRecord record) {
        return new CheckinResultResponse(record.getTicketId(), record.getOutcome().name(), record.getDetail(), record.getServerReceivedAt(), record.getEntryNo(),
                record.getIdempotencyKey(), null, null, null, null, null);
    }

    /** Per-item protocol error in a batch (no ticket/outcome of any earlier record is ever disclosed). */
    public static CheckinResultResponse error(UUID idempotencyKey, String error) {
        return new CheckinResultResponse(null, null, null, null, null, idempotencyKey, null, null, null, null, error);
    }
}
