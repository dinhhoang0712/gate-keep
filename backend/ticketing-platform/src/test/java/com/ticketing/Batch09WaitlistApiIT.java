package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BATCH-09 F-B09-05 (TL-approved): GET /api/my/waitlist gains eventName and offerExpiresAt, additively, in one query, with the same authorization. */
class Batch09WaitlistApiIT extends Batch04ItSupport {

    @Autowired WaitlistPromotionService promotion;
    @Autowired jakarta.persistence.EntityManagerFactory emf;

    private JsonNode mine(String owner) throws Exception {
        return body(mvc.perform(get("/api/my/waitlist").with(buyer(owner))).andExpect(status().isOk()).andReturn());
    }

    private String eventNameOf(UUID typeId) {
        return db.queryForObject("SELECT e.name FROM events e JOIN ticket_types t ON t.event_id = e.event_id WHERE t.ticket_type_id = ?", String.class, typeId);
    }

    @Test
    void W_API_01_aWaitingEntryCarriesTheEventNameAndNoOfferDeadlineAndKeepsEveryOldField() throws Exception {
        UUID type = openType(1_000, 2, 1);
        String blocker = email("blk"), queued = email("q");
        hold(blocker, type, 2);
        assertThat(joinWaitlist(queued, type, 2).getResponse().getStatus()).isEqualTo(201);
        JsonNode list = mine(queued);
        assertThat(list).hasSize(1);
        JsonNode e = list.get(0);
        assertThat(e.fieldNames()).toIterable().contains("entryId", "ticketTypeId", "quantity", "status", "reservationId", "failureReason", "offeredAt", "createdAt", "eventName", "offerExpiresAt");
        assertThat(e.get("status").asText()).isEqualTo("WAITING");
        assertThat(e.get("eventName").asText()).isEqualTo(eventNameOf(type));
        assertThat(e.get("offerExpiresAt").isNull()).isTrue();
        assertThat(e.has("position")).as("no invented queue position").isFalse();
    }

    @Test
    void W_API_02_anOfferShowsTheRealHoldDeadlineAndItDisappearsOnceTheOfferIsGone() throws Exception {
        UUID type = openType(1_000, 2, 1);
        String blockerOwner = email("blk"), queued = email("q");
        UUID blocker = hold(blockerOwner, type, 2);
        joinWaitlist(queued, type, 2);
        assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);
        UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, queued);
        assertThat(promotion.promote(entry)).isTrue();
        UUID offer = db.queryForObject("SELECT reservation_id FROM waitlist_entries WHERE entry_id=?", UUID.class, entry);

        JsonNode e = mine(queued).get(0);
        assertThat(e.get("status").asText()).isEqualTo("OFFERED");
        Instant real = db.queryForObject("SELECT min(reservation_expires_at) FROM tickets WHERE reservation_id=? AND status='RESERVED'", java.sql.Timestamp.class, offer).toInstant();
        assertThat(Instant.parse(e.get("offerExpiresAt").asText())).isEqualTo(real);

        assertThat(cancelStatus(buyer(queued), offer)).isEqualTo(204);
        promotion.settleOffers();
        JsonNode after = mine(queued).get(0);
        assertThat(after.get("status").asText()).isEqualTo("EXPIRED");
        assertThat(after.get("offerExpiresAt").isNull()).isTrue();
    }

    @Test
    void W_API_03_aBuyerOnlySeesOwnEntriesAndAnonymousIsRefused() throws Exception {
        UUID type = openType(1_000, 1, 1);
        String blocker = email("blk"), a = email("a"), b = email("b");
        hold(blocker, type, 1);
        joinWaitlist(a, type, 1);
        assertThat(mine(a)).hasSize(1);
        assertThat(mine(b)).isEmpty();
        mvc.perform(get("/api/my/waitlist")).andExpect(status().isUnauthorized());
    }

    @Test
    void W_API_04_theListIsOneQueryWhateverItsSizeAndNewestFirst() throws Exception {
        String queued = email("many");
        List<UUID> types = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            UUID t = openType(1_000, 1, 1);
            hold(email("blk"), t, 1);
            assertThat(joinWaitlist(queued, t, 1).getResponse().getStatus()).isEqualTo(201);
            types.add(t);
        }
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        mine(queued); // warm: authority/security lookups happen once
        stats.clear();
        JsonNode list = mine(queued);
        long statements = stats.getPrepareStatementCount();
        assertThat(list).hasSize(4);
        assertThat(list.get(0).get("ticketTypeId").asText()).isEqualTo(types.get(3).toString()); // createdAt DESC
        assertThat(statements).as("statements for a 4-entry list (must not grow per entry)").isLessThanOrEqualTo(2);
    }
}
