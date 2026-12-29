package com.ticketing.shared.application.port;

import java.util.UUID;

/**
 * Called by catalog inside the cancellation transaction: records one delivery per distinct affected recipient (ticket owners and
 * holders of ISSUED or RESERVED tickets). Deduplicated per recipient + event + type. Returns the number of recipients queued.
 */
public interface EventCancellationNotificationPort {
    /** Name and reason are passed in because the event row may not be flushed yet inside the cancelling transaction. */
    int enqueueForCancelledEvent(UUID eventId, String eventName, String reason);
}
