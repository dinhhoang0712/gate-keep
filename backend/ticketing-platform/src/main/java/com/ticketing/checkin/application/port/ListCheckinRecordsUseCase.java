package com.ticketing.checkin.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Operational admission history (BATCH-07, F7-10). Read-only; never returns QR payloads, holder names or e-mail addresses. */
public interface ListCheckinRecordsUseCase {

    record Row(long id, UUID ticketId, UUID eventId, UUID deviceId, String deviceLabel, String outcome, Integer entryNo,
               Instant serverReceivedAt, String detail) {
    }

    record Page(List<Row> items, int page, int size, long total) {
    }

    /** Event-scoped history for managers. {@code outcome}, {@code deviceId}, {@code from}, {@code to} are optional filters. */
    Page listForEvent(UUID eventId, String outcome, UUID deviceId, Instant from, Instant to, int page, int size);

    /** The calling device's own recent attempts (scanner portal), newest first, bounded. */
    List<Row> recentForDevice(UUID deviceId, int limit);

    /** Device session facts for the scanner portal setup (no secrets). */
    record DeviceSession(UUID deviceId, String label, String status, UUID eventId, String eventName, String eventStatus, Instant lastSeenAt) {
    }

    java.util.Optional<DeviceSession> sessionFor(UUID deviceId);
}
