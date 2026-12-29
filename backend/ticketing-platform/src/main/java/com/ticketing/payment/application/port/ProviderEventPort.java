package com.ticketing.payment.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Sanitized provider observations (D-04). Never receives secrets, signatures, raw payloads or card data. */
public interface ProviderEventPort {

    record ProviderEvent(UUID paymentRequestId, String direction, String classification, String responseCode,
                         String transactionStatus, String providerTxnNo, String transactionType, Long amountCents,
                         boolean tmnCodeMatch, boolean signatureVerified, String fingerprintSeed) {
    }

    record Stored(long eventId, UUID paymentRequestId, String direction, String classification, String responseCode,
                  String transactionStatus, String providerTxnNo, String transactionType, Long amountCents,
                  boolean tmnCodeMatch, boolean signatureVerified, Instant occurredAt) {
    }

    /** Idempotent per (payment, direction, fingerprint); returns true when a new observation was stored. */
    boolean record(ProviderEvent event);

    List<Stored> forPayment(UUID paymentRequestId);
}
