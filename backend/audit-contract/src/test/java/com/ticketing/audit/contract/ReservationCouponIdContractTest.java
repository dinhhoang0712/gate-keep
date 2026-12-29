package com.ticketing.audit.contract;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-09 F-B09-04 (TL-approved): {@code coupon_id} (the coupon's UUID, never its code) is an optional METADATA key of RESERVATION_CREATED and
 * RESERVATION_EXPIRED_OR_CANCELLED. Additive and backward compatible: events stored before the change (no key) still verify, no action is added.
 */
class ReservationCouponIdContractTest {
    private static final String ID = "9f2f5b2e-8a47-4f0e-b6a9-3f8c6d1e2a11";
    private static final String COUPON = "c0a1b2c3-d4e5-4f60-8a7b-9c8d7e6f5a4b";
    private final EnvelopeVerifier verifier = EnvelopeVerifier.defaultVerifier(32768);

    @SuppressWarnings("unchecked")
    private String envelope(String action, String reasonCode, Map<String, Object> before, Map<String, Object> after, Map<String, Object> meta) throws Exception {
        Map<String, Object> m = (Map<String, Object>) StrictJsonParser.parse(Files.readString(ContractFixtures.fixtures("valid").stream()
                .filter(p -> p.getFileName().toString().equals("offline-provisional-observation.json")).findFirst().orElseThrow()));
        m.put("action", action);
        m.put("outcome", "SUCCESS");
        m.put("reasonCode", reasonCode == null ? JsonNull.INSTANCE : reasonCode);
        m.put("resource", new LinkedHashMap<>(Map.of("type", "RESERVATION", "id", ID)));
        Map<String, Object> actor = new LinkedHashMap<>((Map<String, Object>) m.get("actor"));
        actor.put("type", "USER");
        actor.put("authorizedRoles", new java.util.ArrayList<>(List.of("USER")));
        actor.put("roleSource", "SERVER_RESOLVED");
        m.put("actor", actor);
        m.put("before", before == null ? JsonNull.INSTANCE : before);
        m.put("after", after);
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

    private String created(Map<String, Object> meta) throws Exception {
        return envelope("RESERVATION_CREATED", null, null, map("status", "RESERVED", "ticket_count", 2L, "total_cents", 900L, "discount_cents", 100L, "coupon_applied", true), meta);
    }

    private String released(Map<String, Object> meta) throws Exception {
        return envelope("RESERVATION_EXPIRED_OR_CANCELLED", "RESERVATION_EXPIRED", map("status", "RESERVED"), map("status", "CANCELLED"), meta);
    }

    @Test
    void newEventsWithCouponIdAndOldEventsWithoutItBothVerify() throws Exception {
        assertThat(verifier.verify(created(map("ticket_type_id", ID, "source", "BUYER", "coupon_id", COUPON))).fingerprint()).isNotBlank();
        assertThat(verifier.verify(created(map("ticket_type_id", ID, "source", "BUYER"))).fingerprint()).isNotBlank(); // no coupon / pre-change event
        assertThat(verifier.verify(released(map("ticket_count", 2L, "coupon_id", COUPON))).fingerprint()).isNotBlank();
        assertThat(verifier.verify(released(map("ticket_count", 2L))).fingerprint()).isNotBlank(); // pre-change event
    }

    @Test
    void theCouponCodeOrAnyOtherPlacementOfTheIdIsRefused() throws Exception {
        for (String key : List.of("coupon_code", "code", "coupon")) {
            String e = created(map("ticket_type_id", ID, "source", "BUYER", key, "SUMMER10"));
            assertThatThrownBy(() -> verifier.verify(e)).isInstanceOf(ContractException.class);
        }
        String inAfter = envelope("RESERVATION_CREATED", null, null,
                map("status", "RESERVED", "ticket_count", 1L, "total_cents", 1L, "discount_cents", 0L, "coupon_applied", true, "coupon_id", COUPON), map("ticket_type_id", ID, "source", "BUYER"));
        assertThatThrownBy(() -> verifier.verify(inAfter)).isInstanceOf(ContractException.class); // metadata only
    }

    @Test
    void noOtherActionGainedTheKeyAndNoActionWasAdded() throws Exception {
        String other = envelope("RESERVATION_CONFIRMED", null, map("status", "RESERVED"), map("status", "ISSUED"), map("coupon_id", COUPON));
        assertThatThrownBy(() -> verifier.verify(other)).isInstanceOf(ContractException.class);
    }
}
