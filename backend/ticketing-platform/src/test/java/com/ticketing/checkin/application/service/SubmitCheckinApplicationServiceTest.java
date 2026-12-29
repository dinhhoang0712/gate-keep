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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.QueryTimeoutException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SubmitCheckinApplicationServiceTest {

    @Mock
    private CheckinRecordRepositoryPort repo;
    @Mock
    private DeviceRepositoryPort devices;
    @Mock
    private TicketQrVerifier verifier;
    @Mock
    private ApiKeyHasher hasher;

    private final Instant now = Instant.parse("2026-12-13T10:00:00Z");
    private SubmitCheckinApplicationService service;

    private final UUID ticketId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final UUID deviceId = UUID.randomUUID();
    private final String deviceKey = "plaintext-key";
    private final String keyHash = "hashed-key";

    @BeforeEach
    void setUp() {
        service = new SubmitCheckinApplicationService(repo, devices, verifier, hasher, Clock.fixed(now, ZoneOffset.UTC), new com.ticketing.support.RecordingAuditPort());
        when(hasher.hash(deviceKey)).thenReturn(keyHash);
        when(repo.findAuthenticatedByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(repo.insert(any())).thenReturn(true);
    }

    private SubmitCheckinCommand command(String qr) {
        return new SubmitCheckinCommand(deviceKey, qr, UUID.randomUUID(), now.minusSeconds(1));
    }

    private CheckinDevice activeDevice() {
        return CheckinDevice.builder().deviceId(deviceId).label("Gate A").status(DeviceStatus.ACTIVE).apiKeyHash(keyHash).build();
    }

    private VerifiedTicketClaims claims() {
        long n = now.getEpochSecond();
        return new VerifiedTicketClaims(ticketId, eventId, UUID.randomUUID(), n - 3600, n + 3600, n - 7200);
    }

    private void authenticated(String qr) {
        when(devices.findByApiKeyHash(keyHash)).thenReturn(Optional.of(activeDevice()));
        when(verifier.verify(qr)).thenReturn(Optional.of(claims()));
    }

    private CheckinRecord scanOutcome(AcceptResult result, CheckinOutcome expected) {
        authenticated("qr");
        when(repo.tryAccept(any())).thenReturn(result);
        CheckinRecord record = service.submitCheckin(command("qr"));
        assertThat(record.getOutcome()).isEqualTo(expected);
        return record;
    }

    @Test
    void acceptsAFreshValidScanFromAnActiveDeviceAndPassesTheServerClockAndSignedWindow() {
        authenticated("qr");
        when(repo.tryAccept(any())).thenReturn(AcceptResult.ACCEPTED);

        CheckinRecord result = service.submitCheckin(command("qr"));

        assertThat(result.getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(result.getRequestFingerprint()).hasSize(64);
        ArgumentCaptor<AdmissionRequest> captor = ArgumentCaptor.forClass(AdmissionRequest.class);
        verify(repo).tryAccept(captor.capture());
        assertThat(captor.getValue().receivedAt()).isEqualTo(now); // server clock, never the client's
        assertThat(captor.getValue().deviceId()).isEqualTo(deviceId);
        assertThat(captor.getValue().validUntil()).isEqualTo(Instant.ofEpochSecond(now.getEpochSecond() + 3600));
    }

    @Test
    void neverSavesTheWholeDeviceEntityAndOnlyTouchesLastSeen() {
        authenticated("qr");
        when(repo.tryAccept(any())).thenReturn(AcceptResult.ACCEPTED);
        service.submitCheckin(command("qr"));
        verify(devices, never()).save(any()); // F7-01
        verify(devices).touchLastSeen(deviceId, now, SubmitCheckinApplicationService.LAST_SEEN_MIN_INTERVAL);
    }

    @Test
    void mapsEveryAuthoritativeAdmissionResultToItsOwnOutcome() {
        scanOutcome(AcceptResult.ALL_ENTRIES_USED, CheckinOutcome.DUPLICATE);
        scanOutcome(AcceptResult.VOIDED, CheckinOutcome.TICKET_VOIDED);
        scanOutcome(AcceptResult.EXPIRED_WINDOW, CheckinOutcome.EXPIRED_WINDOW);
        scanOutcome(AcceptResult.EVENT_CANCELLED, CheckinOutcome.EVENT_CANCELLED); // not TICKET_VOIDED (D-B07-02)
        scanOutcome(AcceptResult.EVENT_NOT_ACTIVE, CheckinOutcome.EVENT_NOT_ACTIVE);
        scanOutcome(AcceptResult.WRONG_EVENT, CheckinOutcome.WRONG_EVENT);
        scanOutcome(AcceptResult.UNKNOWN_TICKET, CheckinOutcome.INVALID_SIGNATURE);
        scanOutcome(AcceptResult.DEVICE_REVOKED, CheckinOutcome.DEVICE_REVOKED);
    }

    @Test
    void anUnknownKeyIsAuditedAndNeverReadsAStoredReplay() {
        SubmitCheckinCommand cmd = new SubmitCheckinCommand("wrong", "qr", UUID.randomUUID(), now);
        when(hasher.hash("wrong")).thenReturn("nope");
        when(devices.findByApiKeyHash("nope")).thenReturn(Optional.empty());
        when(verifier.verify("qr")).thenReturn(Optional.of(claims()));

        CheckinRecord result = service.submitCheckin(cmd);

        assertThat(result.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        verify(repo, never()).findAuthenticatedByIdempotencyKey(any()); // F7-03: authorization before replay
        verify(repo, never()).tryAccept(any());
    }

    @Test
    void aMissingKeyIsRejectedWithoutAnyLookup() {
        CheckinRecord result = service.submitCheckin(new SubmitCheckinCommand(null, "qr", UUID.randomUUID(), now));
        assertThat(result.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        verify(devices, never()).findByApiKeyHash(anyString());
        verify(repo, never()).findAuthenticatedByIdempotencyKey(any());
    }

    @Test
    void aRevokedDeviceGetsDeviceRevokedEvenIfItsOwnEarlierScanIsStored() {
        CheckinDevice revoked = CheckinDevice.builder().deviceId(deviceId).status(DeviceStatus.REVOKED).revokedAt(now).build();
        when(devices.findByApiKeyHash(keyHash)).thenReturn(Optional.of(revoked));
        when(verifier.verify("qr")).thenReturn(Optional.of(claims()));
        when(repo.findAuthenticatedByIdempotencyKey(any())).thenReturn(Optional.of(CheckinRecord.builder()
                .deviceId(deviceId).ticketId(ticketId).outcome(CheckinOutcome.ACCEPTED).build()));

        CheckinRecord result = service.submitCheckin(command("qr"));

        assertThat(result.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        verify(repo, never()).findAuthenticatedByIdempotencyKey(any());
        verify(devices, never()).touchLastSeen(any(), any(), any());
    }

    @Test
    void sameDeviceSamePayloadReplayReturnsThePriorRecordWithoutAnotherAdmission() {
        authenticated("qr");
        SubmitCheckinCommand cmd = command("qr");
        String fp = SubmitCheckinApplicationService.fingerprint(deviceId, cmd);
        CheckinRecord prior = CheckinRecord.builder().deviceId(deviceId).ticketId(ticketId).outcome(CheckinOutcome.ACCEPTED)
                .requestFingerprint(fp).entryNo(1).build();
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.of(prior));

        assertThat(service.submitCheckin(cmd)).isSameAs(prior);
        verify(repo, never()).tryAccept(any());
        verify(repo, never()).insert(any());
    }

    @Test
    void anotherDeviceReusingTheIdentifierIsAProtocolConflict() {
        authenticated("qr");
        SubmitCheckinCommand cmd = command("qr");
        CheckinRecord prior = CheckinRecord.builder().deviceId(UUID.randomUUID()).ticketId(ticketId).outcome(CheckinOutcome.ACCEPTED)
                .requestFingerprint("x").build();
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.of(prior));

        assertThatThrownBy(() -> service.submitCheckin(cmd)).isInstanceOf(CheckinRequestConflictException.class);
    }

    @Test
    void theSameDeviceChangingThePayloadIsAProtocolConflict() {
        authenticated("qr");
        SubmitCheckinCommand cmd = command("qr");
        CheckinRecord prior = CheckinRecord.builder().deviceId(deviceId).ticketId(ticketId).outcome(CheckinOutcome.ACCEPTED)
                .requestFingerprint(SubmitCheckinApplicationService.fingerprint(deviceId, command("other-qr"))).build();
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.of(prior));

        assertThatThrownBy(() -> service.submitCheckin(cmd)).isInstanceOf(CheckinRequestConflictException.class);
    }

    @Test
    void aLegacyRecordWithoutFingerprintIsComparedOnDeviceTimeAndTicketOnly() {
        authenticated("qr");
        SubmitCheckinCommand cmd = command("qr");
        CheckinRecord legacySame = CheckinRecord.builder().deviceId(deviceId).ticketId(ticketId).clientCheckinAt(cmd.clientCheckinAt())
                .outcome(CheckinOutcome.ACCEPTED).build();
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.of(legacySame));
        assertThat(service.submitCheckin(cmd)).isSameAs(legacySame);

        CheckinRecord legacyOtherTime = CheckinRecord.builder().deviceId(deviceId).ticketId(ticketId)
                .clientCheckinAt(cmd.clientCheckinAt().minusSeconds(5)).outcome(CheckinOutcome.ACCEPTED).build();
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.of(legacyOtherTime));
        assertThatThrownBy(() -> service.submitCheckin(cmd)).isInstanceOf(CheckinRequestConflictException.class);
    }

    @Test
    void aConcurrentIdenticalRequestThatLostTheInsertRaceIsReplayedNotFailed() {
        authenticated("qr");
        SubmitCheckinCommand cmd = command("qr");
        CheckinRecord winner = CheckinRecord.builder().deviceId(deviceId).ticketId(ticketId).outcome(CheckinOutcome.ACCEPTED)
                .requestFingerprint(SubmitCheckinApplicationService.fingerprint(deviceId, cmd)).entryNo(1).build();
        when(repo.tryAccept(any())).thenReturn(AcceptResult.KEY_CONFLICT);
        when(repo.findAuthenticatedByIdempotencyKey(cmd.idempotencyKey())).thenReturn(Optional.empty(), Optional.of(winner));

        assertThat(service.submitCheckin(cmd)).isSameAs(winner);
    }

    @Test
    void rejectsAnUnverifiableQrPayloadForAnAuthenticatedDevice() {
        when(devices.findByApiKeyHash(keyHash)).thenReturn(Optional.of(activeDevice()));
        when(verifier.verify("bad")).thenReturn(Optional.empty());
        assertThat(service.submitCheckin(command("bad")).getOutcome()).isEqualTo(CheckinOutcome.INVALID_SIGNATURE);
        verify(repo, never()).tryAccept(any());
    }

    @Test
    void rejectsADeviceRegisteredForADifferentEventAndAcceptsItsOwn() {
        CheckinDevice other = CheckinDevice.builder().deviceId(deviceId).status(DeviceStatus.ACTIVE).apiKeyHash(keyHash).eventId(UUID.randomUUID()).build();
        when(devices.findByApiKeyHash(keyHash)).thenReturn(Optional.of(other));
        when(verifier.verify("qr")).thenReturn(Optional.of(claims()));
        assertThat(service.submitCheckin(command("qr")).getOutcome()).isEqualTo(CheckinOutcome.WRONG_EVENT);

        CheckinDevice own = CheckinDevice.builder().deviceId(deviceId).status(DeviceStatus.ACTIVE).apiKeyHash(keyHash).eventId(eventId).build();
        when(devices.findByApiKeyHash(keyHash)).thenReturn(Optional.of(own));
        when(repo.tryAccept(any())).thenReturn(AcceptResult.ACCEPTED);
        assertThat(service.submitCheckin(command("qr")).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
    }

    @Test
    void batchIsolatesAConflictingItemAndATemporaryFailureFromTheRest() {
        authenticated("qr");
        when(repo.tryAccept(any())).thenReturn(AcceptResult.ACCEPTED);
        SubmitCheckinCommand ok = command("qr");
        SubmitCheckinCommand conflict = command("qr");
        SubmitCheckinCommand failing = command("qr");
        when(repo.findAuthenticatedByIdempotencyKey(conflict.idempotencyKey())).thenReturn(Optional.of(CheckinRecord.builder()
                .deviceId(UUID.randomUUID()).outcome(CheckinOutcome.ACCEPTED).requestFingerprint("x").build()));
        when(repo.findAuthenticatedByIdempotencyKey(failing.idempotencyKey())).thenThrow(new QueryTimeoutException("db"));

        List<SubmitCheckinUseCase.BatchItemResult> results = service.submitCheckinBatch(List.of(ok, conflict, failing, command("qr")));

        assertThat(results).hasSize(4);
        assertThat(results.get(0).record().getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(results.get(1).error()).isEqualTo("CHECKIN_REQUEST_CONFLICT");
        assertThat(results.get(1).record()).isNull(); // nothing of the earlier record is disclosed
        assertThat(results.get(2).error()).isEqualTo("TEMPORARY_FAILURE");
        assertThat(results.get(3).record().getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
    }

    @Test
    void theFingerprintBindsDevicePayloadAndClientTime() {
        SubmitCheckinCommand base = new SubmitCheckinCommand(deviceKey, "qr", UUID.randomUUID(), now);
        String f = SubmitCheckinApplicationService.fingerprint(deviceId, base);
        assertThat(SubmitCheckinApplicationService.fingerprint(deviceId, base)).isEqualTo(f);
        assertThat(SubmitCheckinApplicationService.fingerprint(UUID.randomUUID(), base)).isNotEqualTo(f);
        assertThat(SubmitCheckinApplicationService.fingerprint(deviceId, new SubmitCheckinCommand(deviceKey, "qr2", base.idempotencyKey(), now))).isNotEqualTo(f);
        assertThat(SubmitCheckinApplicationService.fingerprint(deviceId, new SubmitCheckinCommand(deviceKey, "qr", base.idempotencyKey(), now.plusSeconds(1)))).isNotEqualTo(f);
        assertThat(SubmitCheckinApplicationService.fingerprint(deviceId, new SubmitCheckinCommand("other-key", "qr", UUID.randomUUID(), now))).isEqualTo(f); // transport fields excluded
    }
}
