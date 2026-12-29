package com.ticketing.audit.reconcile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Read-only view of one source service's audit ledger. Every failure to obtain a trustworthy answer is a {@link SourceUnavailableException}. */
public interface SourceClient {
    record Entry(String eventId, String fingerprint, String deliveryStatus, Instant publishedAt, Instant createdAt) {
    }

    /** {@code nextAfterEventId} is null on the last page. */
    record Page(List<Entry> events, String nextAfterEventId) {
    }

    Page manifest(String afterEventId, int limit) throws SourceUnavailableException;

    /** The stored envelope as JSON text, or empty when the source has no such event (404). */
    Optional<String> envelope(String eventId) throws SourceUnavailableException;
}
