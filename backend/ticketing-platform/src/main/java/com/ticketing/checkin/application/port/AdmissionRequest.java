package com.ticketing.checkin.application.port;

import com.ticketing.checkin.domain.model.CheckinRecord;

import java.time.Instant;
import java.util.UUID;

/**
 * Everything the authoritative admission step needs. Locks are taken in the order G -> L1 (event) -> L6 (ticket) -> L7
 * (device row); {@code validFrom}/{@code validUntil} come from the verified QR, {@code receivedAt} is the server clock.
 */
public record AdmissionRequest(CheckinRecord record, int maxEntries, UUID deviceId,
                               Instant validFrom, Instant validUntil, Instant receivedAt) {
}
