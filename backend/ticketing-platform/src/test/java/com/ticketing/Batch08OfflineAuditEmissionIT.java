package com.ticketing;

import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.service.OfflineAuthorityService;
import com.ticketing.checkin.application.service.OfflineSyncService;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shape of the AE-OFF facts the offline services emit, checked against the allowlist PROPOSED to SESSION-AUDIT (doc 37 + phase-05 delta). The shared
 * audit-contract is NOT changed by BATCH-08, so AuditPort is a mock here: this proves WHAT is emitted (actions, outcomes, actors, keys, provenance,
 * sanitisation, deterministic ids) and that emission never carries a QR payload, key or free text. It does NOT prove the real ledger accepts it:
 * that needs the contract change (status: PENDING_CONTRACT).
 */
@TestPropertySource(properties = "ticketing.checkin.offline.audit-enabled=true")
class Batch08OfflineAuditEmissionIT extends AdmissionITSupport {

    @MockBean AuditPort audit;
    @Autowired OfflineAuthorityService authority;
    @Autowired OfflineSyncService sync;

    /** The allowlist proposed to SESSION-AUDIT: action -> allowed keys per part. */
    private static final Map<String, Map<String, Set<String>>> PROPOSED = Map.of(
            "OFFLINE_AUTHORITY_DESIGNATED", Map.of("after", Set.of("state", "epoch"), "metadata", Set.of("device_id")),
            "OFFLINE_AUTHORITY_STATE_CHANGED", Map.of("before", Set.of("state"), "after", Set.of("state", "epoch"), "metadata", Set.of("device_id", "reason")),
            "OFFLINE_AUTHORITY_CLOSED", Map.of("before", Set.of("state"), "after", Set.of("state", "resolution"), "metadata", Set.of("device_id", "evidence_kind", "evidence_ref_digest")),
            "OFFLINE_SNAPSHOT_CREATED", Map.of("after", Set.of("version", "denied_count"), "metadata", Set.of("designation_id", "deny_digest")),
            "LOCAL_PROVISIONAL_ADMISSION_OBSERVED", Map.of("after", Set.of("local_decision"), "metadata", Set.of("offline_seq", "designation_id", "authority_epoch", "source",
                    "client_reported_at", "server_received_at", "local_reason", "ticket_id", "authoritative_outcome", "record_id", "reconciliation_status")),
            "SYNC_BATCH_RECEIVED", Map.of("after", Set.of("item_count"), "metadata", Set.of("designation_id", "authority_epoch", "closing")),
            "SYNC_BATCH_ACKNOWLEDGED", Map.of("after", Set.of("item_count", "acked_count"), "metadata", Set.of("designation_id", "authority_epoch")),
            "SYNC_CONFLICT_DETECTED", Map.of("metadata", Set.of("batch_id", "designation_id", "authority_epoch", "offline_seq")));

    @BeforeEach
    void actor() {
        when(audit.currentActor()).thenReturn(AuditActor.system());
    }

    private List<AuditFact> emitted() {
        ArgumentCaptor<AuditFact> c = ArgumentCaptor.forClass(AuditFact.class);
        List<AuditFact> all = new ArrayList<>();
        verify(audit, atLeast(0)).recordOnce(any(), c.capture());
        all.addAll(c.getAllValues());
        ArgumentCaptor<AuditFact> d = ArgumentCaptor.forClass(AuditFact.class);
        verify(audit, atLeast(0)).recordOnceDurably(any(), d.capture());
        all.addAll(d.getAllValues());
        return all;
    }

    private static OfflineSyncService.Item item(UUID key, long seq, String kind, String decision, String qr, Instant at) {
        return new OfflineSyncService.Item(key, seq, kind, decision, "R", qr, at);
    }

    @Test
    void everyOfflineFactIsAllowlistedSanitisedAndCarriesProvenance() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t1 = ticket(eventId, newType(eventId, 1).getTicketTypeId()), t2 = ticket(eventId, newType(eventId, 1).getTicketTypeId());
        RegisteredDevice dev = device(eventId);
        UUID designation = authority.designate(eventId, dev.device().getDeviceId(), "admin@example.com").designationId();
        authority.activate(designation);
        Instant at = Instant.now().minusSeconds(60);
        UUID batch = UUID.randomUUID(), k1 = UUID.randomUUID(), k2 = UUID.randomUUID();
        authority.revoke(designation); // a closing synchronisation is made by a device whose authority ended
        var res = sync.sync(new OfflineSyncService.Command(dev.plaintextApiKey(), batch, designation, 1, true, List.of(
                item(k1, 1, "ADMISSION", "PROVISIONAL_ADMIT", t1.getQrPayload(), at), item(k2, 2, "OBSERVATION", "PROVISIONAL_DENY", t2.getQrPayload(), at))));
        assertThat(res.items()).allMatch(i -> "ACKED".equals(i.status()));
        assertThat(res.closeCandidate()).isTrue();
        authority.close(designation, "E1", "closing sync, free text with PII: someone@example.com", "admin@example.com");

        List<AuditFact> facts = emitted();
        assertThat(facts).extracting(AuditFact::action).contains("OFFLINE_AUTHORITY_DESIGNATED", "OFFLINE_AUTHORITY_STATE_CHANGED", "OFFLINE_SNAPSHOT_CREATED",
                "SYNC_BATCH_RECEIVED", "LOCAL_PROVISIONAL_ADMISSION_OBSERVED", "SYNC_BATCH_ACKNOWLEDGED", "OFFLINE_AUTHORITY_CLOSED");
        for (AuditFact f : facts) {
            Map<String, Set<String>> allowed = PROPOSED.get(f.action());
            if (allowed == null) continue; // facts of other modules (device registration, admissions) are not under test here
            assertThat(allowed.getOrDefault("before", Set.of())).as(f.action() + " before").containsAll(f.before() == null ? Set.of() : f.before().keySet());
            assertThat(allowed.getOrDefault("after", Set.of())).as(f.action() + " after").containsAll(f.after() == null ? Set.of() : f.after().keySet());
            assertThat(allowed.getOrDefault("metadata", Set.of())).as(f.action() + " metadata").containsAll(f.metadata() == null ? Set.of() : f.metadata().keySet());
            assertThat(f.toString()).as("no secrets / personal data / QR").doesNotContain(dev.plaintextApiKey(), t1.getQrPayload(), "someone@example.com", "PII");
        }
        AuditFact obs = facts.stream().filter(f -> f.action().equals("LOCAL_PROVISIONAL_ADMISSION_OBSERVED") && k1.toString().equals(f.resourceId())).findFirst().orElseThrow();
        assertThat(obs.outcome()).isEqualTo("OBSERVED");
        assertThat(obs.actor()).isEqualTo(AuditActor.device(dev.device().getDeviceId()));
        assertThat(obs.after()).containsEntry("local_decision", "PROVISIONAL_ADMIT");
        assertThat(obs.metadata()).containsEntry("authoritative_outcome", "ACCEPTED").containsEntry("source", "OFFLINE_SYNC").containsEntry("offline_seq", 1L);
        assertThat(obs.metadata().get("record_id")).as("links the claim to the engine's authoritative record").isNotNull();
        assertThat(obs.scopeEventId()).isEqualTo(eventId);
        AuditFact closed = facts.stream().filter(f -> f.action().equals("OFFLINE_AUTHORITY_CLOSED")).findFirst().orElseThrow();
        assertThat(closed.metadata().get("evidence_ref_digest").toString()).hasSize(16);
        assertThat(facts.stream().filter(f -> f.action().equals("OFFLINE_SNAPSHOT_CREATED"))).hasSize(1);
    }

    @Test
    void refusedBatchesAreRecordedDurablyAsDeniedWithTheDeviceAsActor() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET status = 'PUBLISHED' WHERE event_id = ?", eventId);
        Ticket t = ticket(eventId, newType(eventId, 1).getTicketTypeId());
        RegisteredDevice dev = device(eventId);
        var cmd = new OfflineSyncService.Command(dev.plaintextApiKey(), UUID.randomUUID(), UUID.randomUUID(), 1, false,
                List.of(item(UUID.randomUUID(), 1, "OBSERVATION", "NO_DECISION", t.getQrPayload(), Instant.now().minusSeconds(30))));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sync.sync(cmd)).extracting("code").isEqualTo("AUTHORITY_NOT_ACTIVE");
        List<AuditFact> facts = emitted();
        AuditFact denied = facts.stream().filter(f -> f.action().equals("SYNC_CONFLICT_DETECTED")).findFirst().orElseThrow();
        assertThat(denied.outcome()).isEqualTo("DENIED");
        assertThat(denied.reasonCode()).isEqualTo("AUTHORITY_NOT_ACTIVE");
        assertThat(denied.actor()).isEqualTo(AuditActor.device(dev.device().getDeviceId()));
        assertThat(count("SELECT count(*) FROM offline_sync_batches WHERE batch_id = ?", cmd.batchId())).isZero();
    }
}
