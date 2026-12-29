package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.AcceptResult;
import com.ticketing.checkin.application.port.AdmissionRequest;
import com.ticketing.checkin.application.port.CheckinRecordRepositoryPort;
import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.application.port.SubmitCheckinUseCase;
import com.ticketing.checkin.domain.exception.CheckinRequestConflictException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import com.ticketing.checkin.infrastructure.security.TicketQrVerifier;
import com.ticketing.checkin.infrastructure.security.VerifiedTicketClaims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * No class-level {@code @Transactional}: each step is scoped on its own (a plain read, a narrow last-seen update, the
 * authoritative {@link CheckinRecordRepositoryPort#tryAccept} transaction, a race-safe insert), so a batch gives every item
 * its own commit.
 * <p>
 * Decision order (BATCH-07): resolve device (read only) -> unknown/revoked device is audited as its own outcome and NEVER
 * reads a replay -> authenticated replay lookup bound to device + canonical fingerprint (other device/payload =
 * {@link CheckinRequestConflictException}, HTTP 409) -> QR signature -> device event scope -> authoritative admission under
 * the G/L1/L6/L7 locks (event state, exact window, ticket allow-list, holds, entries, device re-check).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SubmitCheckinApplicationService implements SubmitCheckinUseCase {

    /** Last-seen is monotonic and throttled so the hot path does not contend with revocation on the device row. */
    static final Duration LAST_SEEN_MIN_INTERVAL = Duration.ofSeconds(5);

    private final CheckinRecordRepositoryPort checkinRecordRepositoryPort;
    private final DeviceRepositoryPort deviceRepositoryPort;
    private final TicketQrVerifier ticketQrVerifier;
    private final ApiKeyHasher apiKeyHasher;
    private final Clock clock;
    private final com.ticketing.shared.application.port.AuditPort audit;

    @Override
    public CheckinRecord submitCheckin(SubmitCheckinCommand command) {
        Instant serverReceivedAt = clock.instant();
        CheckinDevice device = resolveDevice(command.deviceApiKey(), serverReceivedAt);
        Optional<VerifiedTicketClaims> claims = ticketQrVerifier.verify(command.qrPayload());

        UUID ticketId = claims.map(VerifiedTicketClaims::ticketId).orElse(null);
        UUID eventId = claims.map(VerifiedTicketClaims::eventId).orElse(null);
        UUID deviceId = device != null ? device.getDeviceId() : null;
        String fingerprint = fingerprint(deviceId, command);

        // Authentication first: an unknown/revoked key gets its own audited outcome and can never read a stored result.
        if (device == null) {
            return persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.DEVICE_NOT_FOUND, "No registered device matches the submitted key");
        }
        if (device.getStatus() == DeviceStatus.REVOKED) {
            return persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.DEVICE_REVOKED, "Device was revoked at " + device.getRevokedAt());
        }
        Optional<CheckinRecord> prior = checkinRecordRepositoryPort.findAuthenticatedByIdempotencyKey(command.idempotencyKey());
        if (prior.isPresent()) {
            return replayOrConflict(prior.get(), deviceId, fingerprint, command, ticketId);
        }
        if (claims.isEmpty()) {
            return persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.INVALID_SIGNATURE, "QR payload failed signature verification or could not be decoded");
        }
        if (device.getEventId() != null && !device.getEventId().equals(eventId)) {
            return persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.WRONG_EVENT, "Device is registered for event " + device.getEventId());
        }

        int maxEntries = claims.get().maxEntries();
        CheckinRecord attempt = buildRecord(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                CheckinOutcome.ACCEPTED, maxEntries > 1 ? "Accepted scan (up to " + maxEntries + " entries)" : "First accepted scan");
        AcceptResult result = checkinRecordRepositoryPort.tryAccept(new AdmissionRequest(attempt, maxEntries, deviceId,
                Instant.ofEpochSecond(claims.get().validFromEpochSeconds()), Instant.ofEpochSecond(claims.get().validUntilEpochSeconds()), serverReceivedAt));
        return switch (result) {
            case ACCEPTED -> attempt;
            case KEY_CONFLICT -> checkinRecordRepositoryPort.findAuthenticatedByIdempotencyKey(command.idempotencyKey())
                    .map(p -> replayOrConflict(p, deviceId, fingerprint, command, ticketId))
                    .orElseThrow(() -> new IllegalStateException("request identity conflict without an owner row"));
            case ALL_ENTRIES_USED -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.DUPLICATE, maxEntries > 1 ? "All " + maxEntries + " entries already used" : "Ticket already checked in");
            case VOIDED -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.TICKET_VOIDED, "Ticket is not admissible (voided, refunded, transferred, cancelled, unissued or under a refund hold)");
            case EXPIRED_WINDOW -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.EXPIRED_WINDOW, "Outside the ticket's valid window [validFrom, validUntil)");
            case EVENT_CANCELLED -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.EVENT_CANCELLED, "The event is cancelled");
            case EVENT_NOT_ACTIVE -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.EVENT_NOT_ACTIVE, "The event is not open for admission");
            case WRONG_EVENT -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.WRONG_EVENT, "Ticket does not belong to the event named in the QR");
            case UNKNOWN_TICKET -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.INVALID_SIGNATURE, "Signed ticket is unknown");
            case DEVICE_REVOKED -> persist(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt,
                    CheckinOutcome.DEVICE_REVOKED, "Device was revoked");
        };
    }

    @Override
    public List<BatchItemResult> submitCheckinBatch(List<SubmitCheckinCommand> commands) {
        List<BatchItemResult> results = new ArrayList<>(commands.size());
        for (SubmitCheckinCommand command : commands) {
            try {
                results.add(BatchItemResult.of(submitCheckin(command)));
            } catch (CheckinRequestConflictException e) {
                results.add(BatchItemResult.error(command.idempotencyKey(), "CHECKIN_REQUEST_CONFLICT"));
            } catch (DataAccessException e) {
                log.warn("Check-in batch item {} failed temporarily: {}", command.idempotencyKey(), e.getClass().getSimpleName());
                results.add(BatchItemResult.error(command.idempotencyKey(), "TEMPORARY_FAILURE"));
            }
        }
        return results;
    }

    private CheckinRecord replayOrConflict(CheckinRecord prior, UUID deviceId, String fingerprint, SubmitCheckinCommand command, UUID ticketId) {
        boolean sameDevice = deviceId.equals(prior.getDeviceId());
        boolean samePayload;
        if (prior.getRequestFingerprint() != null) {
            samePayload = prior.getRequestFingerprint().equals(fingerprint);
        } else { // legacy row (pre-V19): no fingerprint can be reconstructed, compare what was stored
            samePayload = prior.getClientCheckinAt() != null && command.clientCheckinAt() != null
                    && prior.getClientCheckinAt().truncatedTo(ChronoUnit.MICROS).equals(command.clientCheckinAt().truncatedTo(ChronoUnit.MICROS))
                    && java.util.Objects.equals(prior.getTicketId(), ticketId);
        }
        if (!sameDevice || !samePayload) {
            log.warn("Check-in request identity conflict for key {}", command.idempotencyKey());
            auditConflict(deviceId, fingerprint, ticketId, prior);
            throw new CheckinRequestConflictException(command.idempotencyKey());
        }
        return prior;
    }

    /**
     * AE-ADM-005: a refused identity reuse creates no checkin_records row, so its only durable trace is this event. It is written in its own
     * short transaction (this method runs outside any transaction) with an id derived from (key, device, payload fingerprint): repeating the
     * identical conflicting request cannot create a second event. It never changes the 409 the caller receives.
     */
    private void auditConflict(UUID deviceId, String fingerprint, UUID ticketId, CheckinRecord prior) {
        try {
            UUID id = com.ticketing.shared.domain.AuditIds.transition("ADMISSION_CONFLICT", prior.getIdempotencyKey() + ":" + deviceId + ":" + fingerprint, "CONFLICT");
            audit.recordOnceDurably(id, com.ticketing.shared.domain.AuditFact.of("ADMISSION_IDEMPOTENCY_CONFLICT", "DENIED",
                            com.ticketing.shared.domain.AuditActor.device(deviceId), "ADMISSION", ticketId)
                    .scope(prior.getEventId()).reason("IDEMPOTENCY_KEY_REUSED")
                    .metadata("request_fingerprint_prefix", fingerprint.substring(0, 16), "ticket_id", ticketId).build());
        } catch (RuntimeException e) {
            log.error("Could not record the idempotency conflict audit event: {}", e.getClass().getSimpleName());
        }
    }

    private CheckinDevice resolveDevice(String deviceApiKey, Instant now) {
        if (deviceApiKey == null || deviceApiKey.isBlank()) {
            return null;
        }
        Optional<CheckinDevice> device = deviceRepositoryPort.findByApiKeyHash(apiKeyHasher.hash(deviceApiKey));
        // Narrow monotonic update of last_seen_at only - never re-saves the entity (F7-01).
        device.filter(d -> d.getStatus() == DeviceStatus.ACTIVE)
                .ifPresent(d -> deviceRepositoryPort.touchLastSeen(d.getDeviceId(), now, LAST_SEEN_MIN_INTERVAL));
        return device.orElse(null);
    }

    /** Canonical logical request: device identity + QR payload + client time (micros); no transport fields. */
    static String fingerprint(UUID deviceId, SubmitCheckinCommand command) {
        String canonical = "v1\n" + deviceId + "\n" + command.qrPayload() + "\n"
                + (command.clientCheckinAt() == null ? "" : command.clientCheckinAt().truncatedTo(ChronoUnit.MICROS));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** Race-safe: if an authenticated record already owns the identity (concurrent identical request) it is replayed or conflicts. */
    private CheckinRecord persist(UUID ticketId, UUID eventId, UUID deviceId, SubmitCheckinCommand command, String fingerprint,
                                  Instant serverReceivedAt, CheckinOutcome outcome, String detail) {
        CheckinRecord record = buildRecord(ticketId, eventId, deviceId, command, fingerprint, serverReceivedAt, outcome, detail);
        if (!checkinRecordRepositoryPort.insert(record)) {
            return checkinRecordRepositoryPort.findAuthenticatedByIdempotencyKey(command.idempotencyKey())
                    .map(p -> deviceId == null ? record : replayOrConflict(p, deviceId, fingerprint, command, ticketId))
                    .orElse(record);
        }
        log.info("Check-in {} for ticket {} (device {}): {}", outcome, ticketId, deviceId, detail);
        return record;
    }

    private CheckinRecord buildRecord(UUID ticketId, UUID eventId, UUID deviceId, SubmitCheckinCommand command, String fingerprint,
                                       Instant serverReceivedAt, CheckinOutcome outcome, String detail) {
        return CheckinRecord.builder()
                .ticketId(ticketId)
                .eventId(eventId)
                .deviceId(deviceId)
                .idempotencyKey(command.idempotencyKey())
                .clientCheckinAt(command.clientCheckinAt())
                .serverReceivedAt(serverReceivedAt)
                .outcome(outcome)
                .detail(detail)
                .createdAt(serverReceivedAt)
                .requestFingerprint(fingerprint)
                .build();
    }
}
