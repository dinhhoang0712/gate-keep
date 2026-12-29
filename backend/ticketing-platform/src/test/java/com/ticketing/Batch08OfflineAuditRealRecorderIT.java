package com.ticketing;

import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.service.OfflineAuthorityService;
import com.ticketing.checkin.application.service.OfflineSyncService;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AE-OFF emission against the REAL JdbcAuditRecorder, ledger and EnvelopeVerifier (the mock-AuditPort IT proves only the fact shape). Every offline
 * envelope written to the Ticketing source ledger must pass the shared contract (schema + allowlist + fingerprint), carry domain OFFLINE, and the
 * audit trail must never create an admission: checkin_records is written by the Admission Engine alone.
 */
@TestPropertySource(properties = "ticketing.checkin.offline.audit-enabled=true")
class Batch08OfflineAuditRealRecorderIT extends AdmissionITSupport {

    @Autowired OfflineAuthorityService authority;
    @Autowired OfflineSyncService sync;

    private static OfflineSyncService.Item item(UUID key, long seq, String kind, String decision, String qr, Instant at) {
        return new OfflineSyncService.Item(key, seq, kind, decision, "R", qr, at);
    }

    private List<String> offlineEnvelopes(UUID eventId) {
        return jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'domain' = 'OFFLINE' AND envelope->'scope'->>'eventId' = ? ORDER BY 1", String.class, eventId.toString());
    }

    @Test
    void realLedgerAcceptsEveryOfflineEnvelopeAndNoAuditPathCreatesAnAdmission() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t1 = ticket(eventId, newType(eventId, 1).getTicketTypeId()), t2 = ticket(eventId, newType(eventId, 1).getTicketTypeId());
        RegisteredDevice dev = device(eventId);
        UUID designation = authority.designate(eventId, dev.device().getDeviceId(), "admin@example.com").designationId();
        authority.activate(designation);
        long recordsBefore = count("SELECT count(*) FROM checkin_records WHERE event_id = ?", eventId);
        Instant at = Instant.now().minusSeconds(60);
        UUID batch = UUID.randomUUID(), k1 = UUID.randomUUID(), k2 = UUID.randomUUID();
        authority.revoke(designation);
        var res = sync.sync(new OfflineSyncService.Command(dev.plaintextApiKey(), batch, designation, 1, true, List.of(
                item(k1, 1, "ADMISSION", "PROVISIONAL_ADMIT", t1.getQrPayload(), at), item(k2, 2, "OBSERVATION", "PROVISIONAL_DENY", t2.getQrPayload(), at))));
        assertThat(res.closeCandidate()).isTrue();
        authority.close(designation, "E1", "free text someone@example.com", "admin@example.com");

        List<String> envelopes = offlineEnvelopes(eventId);
        assertThat(envelopes).as("offline envelopes in the real ledger").hasSizeGreaterThanOrEqualTo(8);
        EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);
        for (String e : envelopes) verifier.verify(e); // schema + allowlist + fingerprint, exactly what the central ingest checks
        assertThat(String.join("", envelopes)).doesNotContain(dev.plaintextApiKey(), t1.getQrPayload(), "someone@example.com");
        // the claim is OBSERVED with the device as actor; the engine's record is the only admission
        assertThat(count("SELECT count(*) FROM audit_source_event WHERE envelope->>'action'='LOCAL_PROVISIONAL_ADMISSION_OBSERVED' AND envelope->>'outcome'='OBSERVED' AND envelope->'actor'->>'type'='DEVICE' AND envelope->'scope'->>'eventId'=?", eventId.toString())).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE event_id = ?", eventId) - recordsBefore).as("only the engine admitted (one ADMIT claim)").isEqualTo(1);
        assertThat(count("SELECT count(*) FROM audit_source_event e LEFT JOIN audit_delivery_state d USING (event_id) WHERE d.event_id IS NULL")).isZero();
    }

    @Test
    void refusedBatchIsRecordedDurablyAsDeniedAndAdmitsNothing() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t = ticket(eventId, newType(eventId, 1).getTicketTypeId());
        RegisteredDevice dev = device(eventId);
        var cmd = new OfflineSyncService.Command(dev.plaintextApiKey(), UUID.randomUUID(), UUID.randomUUID(), 1, false,
                List.of(item(UUID.randomUUID(), 1, "ADMISSION", "PROVISIONAL_ADMIT", t.getQrPayload(), Instant.now().minusSeconds(30))));
        assertThatThrownBy(() -> sync.sync(cmd)).extracting("code").isEqualTo("AUTHORITY_NOT_ACTIVE");
        // an unknown designation carries no event scope (the event cannot be trusted), so the fact is found by its batch resource id
        List<String> envelopes = jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action'='SYNC_CONFLICT_DETECTED' AND envelope->>'outcome'='DENIED' AND envelope->'resource'->>'id'=?", String.class, cmd.batchId().toString());
        assertThat(envelopes).hasSize(1);
        EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);
        envelopes.forEach(verifier::verify);
        assertThat(envelopes.get(0)).contains("\"OFFLINE\"").contains(dev.device().getDeviceId().toString());
        assertThat(count("SELECT count(*) FROM checkin_records WHERE event_id = ?", eventId)).isZero();
        assertThat(count("SELECT count(*) FROM offline_observations WHERE event_id = ?", eventId)).isZero();
    }

    @Test
    void recoveryIsAuditedOnceAfterTheItemsAreStoredAndNeverForARejectedOrRepeatedRequest() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t = ticket(eventId, newType(eventId, 1).getTicketTypeId());
        RegisteredDevice dev = device(eventId);
        UUID designation = authority.designate(eventId, dev.device().getDeviceId(), "admin@example.com").designationId();
        authority.activate(designation);
        Instant at = Instant.now().minusSeconds(60);
        var items = List.of(item(UUID.randomUUID(), 1, "ADMISSION", "PROVISIONAL_ADMIT", t.getQrPayload(), at), item(UUID.randomUUID(), 2, "OBSERVATION", "PROVISIONAL_DENY", t.getQrPayload(), at));
        String recovered = "SELECT envelope::text FROM audit_source_event WHERE envelope->>'action'='OFFLINE_OBSERVATIONS_RECOVERED' AND envelope->'resource'->>'id'=?";

        // rejected: an ACTIVE device synchronises itself; an empty import is a bad request: neither writes anything nor audits a success
        assertThatThrownBy(() -> sync.recoverFromRevokedDevice(designation, items, "admin@example.com")).extracting("code").isEqualTo("AUTHORITY_NOT_ACTIVE");
        assertThatThrownBy(() -> sync.recoverFromRevokedDevice(designation, List.of(), "admin@example.com")).extracting("code").isEqualTo("OFFLINE_BAD_REQUEST");
        assertThat(jdbc.queryForList(recovered, String.class, designation.toString())).isEmpty();
        assertThat(count("SELECT count(*) FROM offline_observations WHERE designation_id = ?", designation)).isZero();

        jdbc.update("UPDATE checkin_devices SET status = 'REVOKED' WHERE device_id = ?", dev.device().getDeviceId());
        long recordsBefore = count("SELECT count(*) FROM checkin_records WHERE event_id = ?", eventId);
        var first = sync.recoverFromRevokedDevice(designation, items, "admin@example.com");
        var replay = sync.recoverFromRevokedDevice(designation, items, "admin@example.com");   // duplicate request: same deterministic batch
        assertThat(replay.batchId()).isEqualTo(first.batchId());
        List<String> envelopes = jdbc.queryForList(recovered, String.class, designation.toString());
        assertThat(envelopes).as("one success event for the batch, however often the same file is imported").hasSize(1);
        EnvelopeVerifier.defaultVerifier(32768).verify(envelopes.get(0));
        assertThat(envelopes.get(0).replace("\": ", "\":")).contains("\"item_count\":2").contains(first.batchId().toString()).contains(dev.device().getDeviceId().toString()).contains("\"OFFLINE\"");
        assertThat(count("SELECT count(*) FROM offline_observations WHERE designation_id = ? AND reconciliation_status = 'RECOVERED_FOR_REVIEW'", designation)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE event_id = ?", eventId) - recordsBefore).as("recovery never admits").isZero();
        // a different file is a different batch and its own event
        var other = List.of(item(UUID.randomUUID(), 3, "OBSERVATION", "NO_DECISION", t.getQrPayload(), at));
        sync.recoverFromRevokedDevice(designation, other, "admin@example.com");
        assertThat(jdbc.queryForList(recovered, String.class, designation.toString())).hasSize(2);
    }
}
