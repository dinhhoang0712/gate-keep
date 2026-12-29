package com.ticketing.checkin.application.port;

/** What {@link CheckinRecordRepositoryPort#tryAccept} decided, atomically per ticket, under the event/ticket/device locks. */
public enum AcceptResult {
    /** Recorded as the next entry for this ticket. */
    ACCEPTED,
    /** Every allowed entry has already been used. */
    ALL_ENTRIES_USED,
    /** The ticket is not an admissible ISSUED ticket (voided, refunded, transferred, cancelled, unissued, refund hold). */
    VOIDED,
    /** The event is CANCELLED. */
    EVENT_CANCELLED,
    /** The event is not PUBLISHED. */
    EVENT_NOT_ACTIVE,
    /** Server time is outside [validFrom, validUntil). */
    EXPIRED_WINDOW,
    /** The device was revoked (observed under the shared device-row lock). */
    DEVICE_REVOKED,
    /** The signed ticket is unknown to the database. */
    UNKNOWN_TICKET,
    /** The ticket belongs to another event than the QR claims. */
    WRONG_EVENT,
    /** The accepted insert collided with an existing request identity: the caller must re-read and replay/conflict. */
    KEY_CONFLICT
}
