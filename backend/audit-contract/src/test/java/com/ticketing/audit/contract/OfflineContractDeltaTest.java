package com.ticketing.audit.contract;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BATCH-08 AE-OFF delta (approved by the TL for the BATCH-08 integration baseline): the real verifier accepts each emitted shape and refuses what it must. */
class OfflineContractDeltaTest {
    private final EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);

    @SuppressWarnings("unchecked")
    private String envelope(String action, String outcome, String resourceType, String actorType, Map<String, Object> before, Map<String, Object> after, Map<String, Object> meta) throws Exception {
        Map<String, Object> m = (Map<String, Object>) StrictJsonParser.parse(Files.readString(ContractFixtures.fixtures("valid").stream()
                .filter(p -> p.getFileName().toString().equals("offline-provisional-observation.json")).findFirst().orElseThrow()));
        m.put("action", action);
        m.put("outcome", outcome);
        m.put("reasonCode", "OBSERVED".equals(outcome) || "SUCCESS".equals(outcome) ? JsonNull.INSTANCE : "DEVICE_REVOKED");
        m.put("resource", new LinkedHashMap<>(Map.of("type", resourceType, "id", "9f2f5b2e-8a47-4f0e-b6a9-3f8c6d1e2a11")));
        Map<String, Object> actor = new LinkedHashMap<>((Map<String, Object>) m.get("actor"));
        actor.put("type", actorType);
        if (actorType.equals("USER")) {
            actor.put("authorizedRoles", new java.util.ArrayList<>(List.of("ADMIN")));
            actor.put("roleSource", "SERVER_RESOLVED");
        } else if (actorType.equals("SYSTEM")) {
            actor.put("id", JsonNull.INSTANCE);
        }
        m.put("actor", actor);
        m.put("before", before == null ? JsonNull.INSTANCE : before);
        m.put("after", after == null ? JsonNull.INSTANCE : after);
        m.put("metadata", meta);
        m.remove("fingerprint");
        m.put("fingerprint", CanonicalJson.sha256Hex(CanonicalJson.canonicalize(m)));
        return CanonicalJson.canonicalize(m);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void everyEmittedShapeIsAcceptedByTheRealVerifier() throws Exception {
        String id = "9f2f5b2e-8a47-4f0e-b6a9-3f8c6d1e2a11";
        List<String> shapes = List.of(
                envelope("OFFLINE_AUTHORITY_DESIGNATED", "SUCCESS", "OFFLINE_DESIGNATION", "USER", null, map("state", "DESIGNATED", "epoch", 1L), map("device_id", id)),
                envelope("OFFLINE_AUTHORITY_STATE_CHANGED", "SUCCESS", "OFFLINE_DESIGNATION", "USER", map("state", "DESIGNATED"), map("state", "ACTIVE", "epoch", 2L), map("device_id", id, "reason", "ACTIVATED")),
                envelope("OFFLINE_AUTHORITY_CLOSED", "SUCCESS", "OFFLINE_DESIGNATION", "USER", map("state", "TERMINATING"), map("state", "CLOSED", "resolution", "CLEAN"),
                        map("device_id", id, "evidence_kind", "TICKET", "evidence_ref_digest", "0123456789abcdef")),
                envelope("OFFLINE_SNAPSHOT_CREATED", "SUCCESS", "OFFLINE_SNAPSHOT", "SYSTEM", null, map("version", 3L, "denied_count", 7L), map("designation_id", id, "deny_digest", "0123456789abcdef")),
                envelope("LOCAL_PROVISIONAL_ADMISSION_OBSERVED", "OBSERVED", "OFFLINE_OBSERVATION", "DEVICE", null, map("local_decision", "PROVISIONAL_ADMIT"),
                        map("offline_seq", 12L, "designation_id", id, "authority_epoch", 2L, "source", "OFFLINE_SYNC", "client_reported_at", "2026-12-13T08:59:58.000Z",
                                "server_received_at", "2026-12-13T09:00:00.000Z", "local_reason", "OK", "ticket_id", id, "authoritative_outcome", "ACCEPTED", "record_id", id, "reconciliation_status", "MATCHED")),
                envelope("SYNC_BATCH_RECEIVED", "SUCCESS", "SYNC_BATCH", "DEVICE", null, map("item_count", 2L), map("designation_id", id, "authority_epoch", 2L, "closing", "true")),
                envelope("SYNC_BATCH_ACKNOWLEDGED", "SUCCESS", "SYNC_BATCH", "DEVICE", null, map("item_count", 2L, "acked_count", 2L), map("designation_id", id, "authority_epoch", 2L)),
                envelope("SYNC_CONFLICT_DETECTED", "DENIED", "SYNC_BATCH", "DEVICE", null, null, map("batch_id", id, "designation_id", id, "authority_epoch", 2L, "offline_seq", 1L)),
                envelope("OFFLINE_OBSERVATIONS_RECOVERED", "SUCCESS", "OFFLINE_DESIGNATION", "USER", null, map("item_count", 5L), map("device_id", id, "batch_id", id)));
        for (String s : shapes) {
            assertThat(verifier.verify(s).fingerprint()).isNotBlank();
        }
    }

    @Test
    void retiredActionsFreeTextAndWrongOutcomesAreRefused() throws Exception {
        String id = "9f2f5b2e-8a47-4f0e-b6a9-3f8c6d1e2a11";
        for (String retired : List.of("CERTIFICATE_ISSUED", "CERTIFICATE_SUPERSEDED", "AUTHORITATIVE_ADMISSION_RESULT", "OFFLINE_AUTHORITY_TERMINATING")) {
            String e = envelope(retired, "SUCCESS", "OFFLINE_DESIGNATION", "SYSTEM", null, null, map());
            assertThatThrownBy(() -> verifier.verify(e)).isInstanceOfSatisfying(ContractException.class, x -> assertThat(x.code()).isEqualTo("ACTION_NOT_ALLOWLISTED"));
        }
        // the free-text evidence reference is not an allowed key (only its digest is)
        String freeText = envelope("OFFLINE_AUTHORITY_CLOSED", "SUCCESS", "OFFLINE_DESIGNATION", "USER", map("state", "TERMINATING"), map("state", "CLOSED", "resolution", "CLEAN"),
                map("device_id", id, "evidence_ref", "ticket #123 gate A"));
        assertThatThrownBy(() -> verifier.verify(freeText)).isInstanceOf(ContractException.class);
        // an observation can only be OBSERVED by a DEVICE
        String wrongOutcome = envelope("LOCAL_PROVISIONAL_ADMISSION_OBSERVED", "SUCCESS", "OFFLINE_OBSERVATION", "DEVICE", null, map("local_decision", "X"), map("offline_seq", 1L));
        assertThatThrownBy(() -> verifier.verify(wrongOutcome)).isInstanceOf(ContractException.class);
    }
}
