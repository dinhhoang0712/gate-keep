package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.audit.contract.EnvelopeVerifier;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** WP12-07: the Ticketing source manifest and point lookup, on the real ledger in PostgreSQL behind the real security chain. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "audit.reconciliation.source.credential=ticketing-reconciliation-credential-0123456789")
class AuditSourceEndpointIT extends AdmissionITSupport {
    private static final String CRED = "ticketing-reconciliation-credential-0123456789";
    private static final String H = "X-Audit-Reconciliation-Credential";

    @Autowired MockMvc mvc;
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode manifest(String after, int limit) throws Exception {
        var req = get("/internal/audit-source/manifest").param("limit", String.valueOf(limit)).header(H, CRED);
        if (after != null) {
            req.param("afterEventId", after);
        }
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private List<String> walk(int size) throws Exception {
        List<String> ids = new ArrayList<>();
        String after = null;
        do {
            JsonNode page = manifest(after, size);
            assertThat(page.get("events").size()).isLessThanOrEqualTo(size);
            page.get("events").forEach(e -> ids.add(e.get("eventId").asText()));
            after = page.get("nextAfterEventId").isNull() ? null : page.get("nextAfterEventId").asText();
        } while (after != null);
        return ids;
    }

    @Test
    void manifestAndPointLookupRequireTheDedicatedCredentialAndExposeExactlyTheLedger() throws Exception {
        for (int i = 0; i < 4; i++) {
            newEvent();
        }
        long total = jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class);
        assertThat(total).isGreaterThanOrEqualTo(4);
        mvc.perform(get("/internal/audit-source/manifest")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/audit-source/manifest").header(H, "nope")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/audit-source/events/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/audit-source/manifest").param("limit", "0").header(H, CRED)).andExpect(status().isBadRequest());
        mvc.perform(post("/internal/audit-source/manifest").header(H, CRED)).andExpect(status().is4xxClientError());

        List<String> all = jdbc.queryForList("SELECT event_id::text FROM audit_source_event ORDER BY event_id", String.class);
        for (int size : new int[] {1, 2, 3, (int) total, (int) total + 1, 1000, 50000}) {
            assertThat(walk(size)).as("page size " + size).isEqualTo(all);
        }
        JsonNode first = manifest(null, 5).get("events").get(0);
        assertThat(first.get("fingerprint").asText()).isEqualTo(jdbc.queryForObject("SELECT fingerprint FROM audit_source_event WHERE event_id = ?::uuid", String.class, first.get("eventId").asText()).trim());

        String id = jdbc.queryForObject("SELECT event_id::text FROM audit_source_event WHERE envelope ? 'eventId' LIMIT 1", String.class); // sibling test leaves a bare-bones row
        String body = mvc.perform(get("/internal/audit-source/events/" + id).header(H, CRED)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(EnvelopeVerifier.defaultVerifier(32768).verify(body).envelope().get("eventId")).isEqualTo(id);
        mvc.perform(get("/internal/audit-source/events/" + UUID.randomUUID()).header(H, CRED)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event", Long.class)).as("read only").isEqualTo(total);
    }

    @Test
    void anUncommittedLedgerInsertIsInvisibleUntilItCommitsThenAppearsEvenWhenItSortsBeforeEverythingSeen() throws Exception {
        newEvent();
        UUID held = new UUID(0L, 9L);
        List<String> before = walk(2);
        try (var con = jdbc.getDataSource().getConnection()) {
            con.setAutoCommit(false);
            try (var st = con.prepareStatement("INSERT INTO audit_source_event (event_id, schema_version, fingerprint, envelope, occurred_at) VALUES (?, '1.0', ?, '{}'::jsonb, now())")) {
                st.setObject(1, held);
                st.setString(2, "b".repeat(64));
                st.executeUpdate();
            }
            try (var st = con.prepareStatement("INSERT INTO audit_delivery_state (event_id) VALUES (?)")) {
                st.setObject(1, held);
                st.executeUpdate();
            }
            assertThat(walk(2)).doesNotContain(held.toString()).isEqualTo(before);
            con.commit();
        }
        List<String> after = walk(2);
        assertThat(after).contains(held.toString()).hasSize(before.size() + 1);
        assertThat(after.get(0)).isEqualTo(held.toString());
    }
}
