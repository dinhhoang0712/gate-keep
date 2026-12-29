package com.ticketing;

import com.ticketing.notification.application.port.EmailSenderPort;
import com.ticketing.notification.application.port.EmailSenderPort.OutboundEmail;
import com.ticketing.notification.application.port.NotificationDeliveryPort;
import com.ticketing.notification.application.port.SendTicketNotificationUseCase;
import com.ticketing.notification.application.port.SendUserNotificationUseCase;
import com.ticketing.notification.application.service.NotificationDeliveryWorker;
import com.ticketing.notification.domain.event.EmailVerificationRequestedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketIssuedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketVoidedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.SocketTimeoutException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * WP10-03/05 mechanics on PostgreSQL 16 (Testcontainers): durable queue, retry 1/5/15, fencing/lease, concurrency, quota guard,
 * ticket validity at send time, cancellation fan-out. The scheduled poller is parked; tests drive {@code runOnce()} with the mutable clock.
 */
@TestPropertySource(properties = {"notification.worker.enabled=true", "notification.worker.initial-delay-ms=3600000", "notification.worker.poll-ms=3600000"})
class Batch10NotificationIT extends Batch04ItSupport {

    @Autowired NotificationDeliveryWorker worker;
    @Autowired NotificationDeliveryPort deliveries;
    @Autowired SendTicketNotificationUseCase ticketNotifications;
    @Autowired SendUserNotificationUseCase userNotifications;
    @MockBean EmailSenderPort mail;

    @BeforeEach
    void clean() {
        db.update("DELETE FROM notification_deliveries");
        reset(mail);
        ReflectionTestUtils.setField(worker, "dailyLimit", 90);
        ReflectionTestUtils.setField(worker, "monthlyLimit", 2900);
    }

    // ------------------------------------------------------------------------------------------------ helpers
    private UUID guestTicket(UUID event, UUID type, String email) throws Exception {
        int s = mvc.perform(post("/api/manage/events/" + event + "/guests").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticketTypeId\":\"" + type + "\",\"guests\":[{\"name\":\"<b>Khách</b> Mời\",\"email\":\"" + email + "\"}]}"))
                .andReturn().getResponse().getStatus();
        assertThat(s).isEqualTo(201);
        return db.queryForObject("SELECT ticket_id FROM tickets WHERE lower(holder_email) = lower(?)", UUID.class, email);
    }

    private TicketIssuedEvent issued(UUID ticket, UUID kafkaEventId, String email) {
        return new TicketIssuedEvent(kafkaEventId, ticket, null, null, "<b>Khách</b> Mời", email, null, null, null, null);
    }

    private Map<String, Object> row(UUID kafkaEventId) {
        return db.queryForMap("SELECT * FROM notification_deliveries WHERE dedup_key = ?", "TICKET_ISSUED:" + kafkaEventId);
    }

    private long rows() {
        return db.queryForObject("SELECT count(*) FROM notification_deliveries", Long.class);
    }

    private void tick(Duration d) {
        CLOCK.now = CLOCK.now.plus(d);
    }

    // ------------------------------------------------------------------------------------------------ delivery of a guest ticket
    @Test
    void N01_guestTicketEmailCarriesInlineQrEscapedNameAndStableIdempotencyKey() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        String guest = email("guest");
        UUID ticket = guestTicket(event, type, guest);
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        assertThat(row(k).get("status")).isEqualTo("PENDING");

        assertThat(worker.runOnce()).isEqualTo(1);

        var captor = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail).send(captor.capture());
        OutboundEmail sent = captor.getValue();
        assertThat(sent.to()).isEqualTo(guest);
        assertThat(sent.html()).isTrue();
        assertThat(sent.inlineImage()).isNotEmpty();
        assertThat(sent.body()).contains("&lt;b&gt;Kh").doesNotContain("<b>Kh");
        Map<String, Object> r = row(k);
        assertThat(r.get("status")).isEqualTo("SENT");
        assertThat(r.get("payload")).isNull();
        assertThat(sent.idempotencyKey()).isEqualTo(r.get("delivery_id").toString());
        assertThat(String.valueOf(r.get("last_error"))).doesNotContain(guest);
    }

    @Test
    void N02_duplicateKafkaEventCreatesOneDeliveryAndOneEmail() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        for (int i = 0; i < 3; i++) ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        assertThat(rows()).isEqualTo(1);
        worker.runOnce();
        worker.runOnce();
        verify(mail, times(1)).send(any());
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest)); // redelivery after SENT
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void N03_transientFailureRetriesAt1_5_15MinutesWithTheSameKeyThenFails() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        doThrow(new MailSendException("Mail server connection failed: Connection refused")).when(mail).send(any());

        Instant t0 = CLOCK.now;
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(row(k).get("status")).isEqualTo("PENDING");
        assertThat(((Timestamp) row(k).get("next_attempt_at")).toInstant()).isCloseTo(t0.plus(Duration.ofMinutes(1)), within(1, java.time.temporal.ChronoUnit.MILLIS));
        assertThat(worker.runOnce()).as("not due yet").isZero();

        tick(Duration.ofMinutes(1));
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(((Timestamp) row(k).get("next_attempt_at")).toInstant()).isCloseTo(CLOCK.now.plus(Duration.ofMinutes(5)), within(1, java.time.temporal.ChronoUnit.MILLIS));
        tick(Duration.ofMinutes(5));
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(((Timestamp) row(k).get("next_attempt_at")).toInstant()).isCloseTo(CLOCK.now.plus(Duration.ofMinutes(15)), within(1, java.time.temporal.ChronoUnit.MILLIS));
        tick(Duration.ofMinutes(15));
        assertThat(worker.runOnce()).isEqualTo(1);

        Map<String, Object> r = row(k);
        assertThat(r.get("status")).as("initial attempt + 3 retries, then stop").isEqualTo("FAILED");
        assertThat(r.get("attempts")).isEqualTo(4);
        assertThat(r.get("payload")).isNull();
        tick(Duration.ofHours(1));
        assertThat(worker.runOnce()).as("no uncontrolled retry loop").isZero();

        var keys = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail, times(4)).send(keys.capture());
        assertThat(keys.getAllValues().stream().map(OutboundEmail::idempotencyKey).distinct()).hasSize(1);
    }

    @Test
    void N04_recoversWhenSmtpComesBackAtTheFirstRetry() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        doThrow(new MailSendException("down")).doNothing().when(mail).send(any());
        worker.runOnce();
        tick(Duration.ofMinutes(1));
        worker.runOnce();
        assertThat(row(k).get("status")).isEqualTo("SENT");
        assertThat(row(k).get("attempts")).isEqualTo(2);
    }

    @Test
    void N05_permanentFailureStopsImmediatelyAndAmbiguousExhaustionIsUnknown() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        String g1 = email("g"), g2 = email("g");
        UUID t1 = guestTicket(event, type, g1), t2 = guestTicket(event, type, g2);
        UUID k1 = UUID.randomUUID(), k2 = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(t1, k1, g1));
        doThrow(new MailAuthenticationException("535 bad credentials")).when(mail).send(any());
        worker.runOnce();
        assertThat(row(k1).get("status")).isEqualTo("FAILED");
        assertThat(row(k1).get("last_error_code")).isEqualTo("SMTP_AUTH");
        assertThat(row(k1).get("attempts")).isEqualTo(1);

        ticketNotifications.handleTicketIssued(issued(t2, k2, g2));
        doThrow(new MailSendException("x", new SocketTimeoutException("Read timed out"))).when(mail).send(any());
        for (Duration d : List.of(Duration.ZERO, Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15))) {
            tick(d);
            worker.runOnce();
        }
        assertThat(row(k2).get("status")).as("outcome of an accepted-or-not message is unknown, not 'failed'").isEqualTo("UNKNOWN");
    }

    // ------------------------------------------------------------------------------------------------ crash / lease / fencing / concurrency
    @Test
    void N06_aCrashedWorkersLeaseExpiresAndTheRowIsReclaimedWithAHigherAttempt() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        var first = deliveries.claimDue(10, 120, 1000, 100000);                 // worker A claims, then "crashes" before recording an outcome
        assertThat(first).hasSize(1);
        assertThat(deliveries.claimDue(10, 120, 1000, 100000)).as("lease still held").isEmpty();
        tick(Duration.ofSeconds(121));
        var second = deliveries.claimDue(10, 120, 1000, 100000);
        assertThat(second).hasSize(1);
        assertThat(second.get(0).attempts()).isEqualTo(2);

        // fencing: the zombie worker A finishing late cannot overwrite the state owned by attempt 2
        deliveries.markSent(first.get(0).deliveryId(), first.get(0).attempts());
        assertThat(row(k).get("status")).isEqualTo("PENDING");
        deliveries.markSent(second.get(0).deliveryId(), second.get(0).attempts());
        assertThat(row(k).get("status")).isEqualTo("SENT");
    }

    @Test
    void N07_concurrentWorkersNeverClaimTheSameRowTwice() throws Exception {
        for (int i = 0; i < 40; i++) {
            deliveries.enqueue("T:" + UUID.randomUUID(), com.ticketing.notification.domain.NotificationType.TICKET_VOIDED, email("r"), null, null, Map.of(), null);
        }
        Set<UUID> seen = ConcurrentHashMap.newKeySet();
        List<UUID> all = java.util.Collections.synchronizedList(new ArrayList<>());
        var pool = Executors.newFixedThreadPool(6);
        CountDownLatch go = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (int w = 0; w < 6; w++) {
            fs.add(pool.submit(() -> {
                go.await();
                for (int i = 0; i < 5; i++) deliveries.claimDue(5, 120, 1000, 100000).forEach(d -> { seen.add(d.deliveryId()); all.add(d.deliveryId()); });
                return null;
            }));
        }
        go.countDown();
        for (var f : fs) f.get();
        pool.shutdown();
        assertThat(all).hasSize(40).doesNotHaveDuplicates();
        assertThat(seen).hasSize(40);
    }

    // ------------------------------------------------------------------------------------------------ validity at send time
    @Test
    void N08_aTicketThatIsNoLongerIssuedIsNeverMailedAsAQr() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        db.update("UPDATE tickets SET status = 'VOID' WHERE ticket_id = ?", ticket);
        worker.runOnce();
        assertThat(row(k).get("status")).isEqualTo("SKIPPED");
        assertThat(row(k).get("last_error_code")).isEqualTo("TICKET_NOT_ISSUED");
        verify(mail, times(0)).send(any());
    }

    @Test
    void N09_voidedNotificationIsDurableAndRetriedInsteadOfSwallowed() {
        UUID k = UUID.randomUUID();
        ticketNotifications.handleTicketVoided(new TicketVoidedEvent(k, UUID.randomUUID(), null, "VOID", "fraud", Instant.now(), "A", email("h")));
        doThrow(new MailSendException("down")).doNothing().when(mail).send(any());
        worker.runOnce();
        assertThat(db.queryForObject("SELECT status FROM notification_deliveries WHERE dedup_key = ?", String.class, "TICKET_VOIDED:" + k)).isEqualTo("PENDING");
        tick(Duration.ofMinutes(1));
        worker.runOnce();
        assertThat(db.queryForObject("SELECT status FROM notification_deliveries WHERE dedup_key = ?", String.class, "TICKET_VOIDED:" + k)).isEqualTo("SENT");
    }

    // ------------------------------------------------------------------------------------------------ event cancellation (FR-NTF-02)
    @Test
    void N10_cancellingAnEventQueuesOneNoticePerDistinctRecipientAndNeverTwice() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 10, 1);
        String g1 = email("g"), g2 = email("g");
        guestTicket(event, type, g1);
        guestTicket(event, type, g2);
        for (int i = 0; i < 2; i++) {
            int s = mvc.perform(patch("/api/event/" + event).with(org()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"CANCELLED\",\"cancelReason\":\"venue closed\"}")).andReturn().getResponse().getStatus();
            assertThat(s).isEqualTo(200);
        }
        var recipients = db.queryForList("SELECT recipient_email FROM notification_deliveries WHERE event_id = ? AND notification_type = 'EVENT_CANCELLED'", String.class, event);
        assertThat(recipients).containsExactlyInAnyOrder(g1.toLowerCase(), g2.toLowerCase());

        worker.runOnce();
        var captor = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail, times(2)).send(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(e -> {
            assertThat(e.body()).contains("cancelled").contains("venue closed");
            assertThat(e.body()).doesNotContain("has been refunded");
        });
    }

    // ------------------------------------------------------------------------------------------------ identity emails
    @Autowired com.ticketing.notification.application.port.TokenSealerPort sealer;

    private EmailVerificationRequestedEvent sealedVerification(String email, String token) {
        String id = UUID.randomUUID().toString();
        return new EmailVerificationRequestedEvent(id, email, "U", null, sealer.seal("EMAIL_VERIFICATION", id, email, token));
    }

    @Test
    void N11_theTokenIsNeverStoredInPlaintextIsMailedOnceAndDroppedAfterwards() {
        String ok = email("u");
        userNotifications.handleEmailVerificationRequested(sealedVerification(ok, "raw-token-1"));
        assertThat(db.queryForObject("SELECT payload FROM notification_deliveries WHERE recipient_email = ?", String.class, ok))
                .contains("v1.k1.").doesNotContain("raw-token-1");
        worker.runOnce();
        var captor = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail).send(captor.capture());
        assertThat(captor.getValue().body()).contains("raw-token-1");
        assertThat(db.queryForObject("SELECT payload FROM notification_deliveries WHERE recipient_email = ?", String.class, ok)).isNull();
    }

    @Test
    void N11b_anExpiredTokenIsNeverMailed() {
        String late = email("u");
        userNotifications.handleEmailVerificationRequested(sealedVerification(late, "raw-token-2"));
        tick(Duration.ofHours(25));
        worker.runOnce();
        verify(mail, times(0)).send(any());
        assertThat(db.queryForObject("SELECT status || ':' || last_error_code FROM notification_deliveries WHERE recipient_email = ?", String.class, late)).isEqualTo("SKIPPED:EXPIRED");
        assertThat(db.queryForObject("SELECT payload FROM notification_deliveries WHERE recipient_email = ?", String.class, late)).isNull();
    }

    @Test
    void N11c_aLegacyPlaintextEventIsSealedBeforeItIsStored() {
        String who = email("u");
        String id = UUID.randomUUID().toString();
        userNotifications.handlePasswordResetRequested(new com.ticketing.notification.domain.event.PasswordResetRequestedEvent(id, who, "U", "legacy-plain-token", null));
        assertThat(db.queryForObject("SELECT payload FROM notification_deliveries WHERE recipient_email = ?", String.class, who))
                .doesNotContain("legacy-plain-token").contains("v1.k1.");
        worker.runOnce();
        var captor = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail).send(captor.capture());
        assertThat(captor.getValue().body()).contains("legacy-plain-token");
    }

    @Test
    void N11d_aTamperedOrForeignSealedTokenIsRejectedAtIngestionNotSilentlyStored() {
        String id = UUID.randomUUID().toString();
        String sealedForOther = sealer.seal("EMAIL_VERIFICATION", id, "victim@x.io", "t");
        long before = rows();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> userNotifications.handleEmailVerificationRequested(
                new EmailVerificationRequestedEvent(id, "attacker@x.io", "U", null, sealedForOther))).isInstanceOf(IllegalArgumentException.class);
        assertThat(rows()).isEqualTo(before);
    }

    // ------------------------------------------------------------------------------------------------ replay of historical account tokens
    @Test
    void R01_aReplayedVerificationEventPastItsLifetimeStoresNoTokenAndSendsNothing() {
        String who = email("replay");
        String id = UUID.randomUUID().toString();
        userNotifications.handleEmailVerificationRequested(
                new EmailVerificationRequestedEvent(id, who, "U", "old-plain-token", null), CLOCK.now.minus(Duration.ofHours(30)));
        worker.runOnce();
        verify(mail, times(0)).send(any());
        assertThat(db.queryForObject("SELECT status || ':' || last_error_code || ':' || coalesce(payload, 'NULL') FROM notification_deliveries WHERE recipient_email = ?",
                String.class, who)).isEqualTo("SKIPPED:TOKEN_EXPIRED_BEFORE_INGESTION:NULL");
        // redelivering the very same record again adds nothing
        userNotifications.handleEmailVerificationRequested(
                new EmailVerificationRequestedEvent(id, who, "U", "old-plain-token", null), CLOCK.now.minus(Duration.ofHours(30)));
        assertThat(db.queryForObject("SELECT count(*) FROM notification_deliveries WHERE recipient_email = ?", Long.class, who)).isEqualTo(1L);
    }

    @Test
    void R02_aReplayedPasswordResetUsesThePublishTimeNotTheIngestionTime() {
        String stale = email("stale");
        userNotifications.handlePasswordResetRequested(
                new com.ticketing.notification.domain.event.PasswordResetRequestedEvent(UUID.randomUUID().toString(), stale, "U", "old-reset", null),
                CLOCK.now.minus(Duration.ofMinutes(61)));
        String fresh = email("fresh");
        Instant published = CLOCK.now.minus(Duration.ofMinutes(10));
        userNotifications.handlePasswordResetRequested(
                new com.ticketing.notification.domain.event.PasswordResetRequestedEvent(UUID.randomUUID().toString(), fresh, "U", "new-reset", null), published);
        worker.runOnce();
        var captor = org.mockito.ArgumentCaptor.forClass(OutboundEmail.class);
        verify(mail, times(1)).send(captor.capture());
        assertThat(captor.getValue().to()).isEqualTo(fresh);
        assertThat(db.queryForObject("SELECT status FROM notification_deliveries WHERE recipient_email = ?", String.class, stale)).isEqualTo("SKIPPED");
        assertThat(((Timestamp) db.queryForObject("SELECT expires_at FROM notification_deliveries WHERE recipient_email = ?", Timestamp.class, fresh)).toInstant())
                .isCloseTo(published.plus(Duration.ofHours(1)), within(1, java.time.temporal.ChronoUnit.MILLIS));
    }

    @Test
    void R03_aPublishTimeInTheFutureCannotExtendTheLifetime() {
        String who = email("future");
        userNotifications.handleEmailVerificationRequested(
                new EmailVerificationRequestedEvent(UUID.randomUUID().toString(), who, "U", "tok", null), CLOCK.now.plus(Duration.ofDays(3)));
        assertThat(((Timestamp) db.queryForObject("SELECT expires_at FROM notification_deliveries WHERE recipient_email = ?", Timestamp.class, who)).toInstant())
                .isCloseTo(CLOCK.now.plus(Duration.ofHours(24)), within(1, java.time.temporal.ChronoUnit.MILLIS));
    }

    // ------------------------------------------------------------------------------------------------ quota + legacy dedup
    @Test
    void N12_dailyQuotaGuardStopsSendingWithoutConsumingAttempts() {
        ReflectionTestUtils.setField(worker, "dailyLimit", 2);
        for (int i = 0; i < 3; i++) {
            ticketNotifications.handleTicketVoided(new TicketVoidedEvent(UUID.randomUUID(), UUID.randomUUID(), null, "VOID", "r", Instant.now(), "A", email("h")));
        }
        worker.runOnce();
        worker.runOnce();
        verify(mail, times(2)).send(any());
        assertThat(db.queryForObject("SELECT count(*) FROM notification_deliveries WHERE status = 'PENDING' AND attempts = 0", Long.class)).isEqualTo(1);
    }

    @Test
    void N13_ticketEmailsDeliveredBeforeTheMigrationAreNotSentAgainOnKafkaRedelivery() throws Exception {
        UUID event = publishedEvent();
        String guest = email("guest");
        UUID ticket = guestTicket(event, type(event, 0, 5, 1), guest);
        UUID k = UUID.randomUUID();
        db.update("INSERT INTO ticket_email_deliveries (event_id) VALUES (?)", k);
        ticketNotifications.handleTicketIssued(issued(ticket, k, guest));
        assertThat(rows()).isZero();
    }

    // ------------------------------------------------------------------------------------------------ WP10-02 idempotent invitation
    private org.springframework.test.web.servlet.MvcResult invite(UUID event, UUID type, String key, String... emails) throws Exception {
        StringBuilder g = new StringBuilder();
        for (int i = 0; i < emails.length; i++) g.append(i > 0 ? "," : "").append("{\"name\":\"G").append(i).append("\",\"email\":\"").append(emails[i]).append("\"}");
        var req = post("/api/manage/events/" + event + "/guests").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticketTypeId\":\"" + type + "\",\"guests\":[" + g + "]}");
        if (key != null) req.header("Idempotency-Key", key);
        return mvc.perform(req).andReturn();
    }

    @Test
    void G01_sameKeyReplaysTheSameTicketsWithoutConsumingQuotaAgain() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        String a = email("g"), b = email("g");
        var first = invite(event, type, "key-1", a, b);
        var again = invite(event, type, "key-1", a, b);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(again.getResponse().getStatus()).isEqualTo(201);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id = ?", Long.class, type)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, type)).isEqualTo(2);
        var ids1 = new java.util.TreeSet<String>(); body(first).forEach(n -> ids1.add(n.get("ticketId").asText()));
        var ids2 = new java.util.TreeSet<String>(); body(again).forEach(n -> ids2.add(n.get("ticketId").asText()));
        assertThat(ids2).isEqualTo(ids1);
        assertThat(db.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope->>'action' = 'GUESTS_INVITED' AND envelope->'scope'->>'eventId' = ?", Long.class, event.toString()))
                .as("a replay is not a second business action").isEqualTo(1);
    }

    @Test
    void G02_sameKeyDifferentBodyIs409AndNothingChanges() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        assertThat(invite(event, type, "key-2", email("g")).getResponse().getStatus()).isEqualTo(201);
        assertThat(invite(event, type, "key-2", email("g")).getResponse().getStatus()).isEqualTo(409);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, type)).isEqualTo(1);
    }

    @Test
    void G03_rejectedInviteReleasesTheKeySoTheRetryCanSucceed() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 1, 1);
        assertThat(invite(event, type, "key-3", email("g"), email("g")).getResponse().getStatus()).as("quota 1, 2 guests").isEqualTo(409);
        assertThat(db.queryForObject("SELECT count(*) FROM guest_invite_requests WHERE event_id = ?", Long.class, event)).isZero();
        assertThat(invite(event, type, "key-3", email("g")).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void G04_concurrentRetriesWithOneKeyIssueExactlyOnce() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 50, 1);
        String a = email("g");
        var pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<java.util.concurrent.Future<Integer>> fs = new ArrayList<>();
        for (int i = 0; i < 8; i++) fs.add(pool.submit(() -> { go.await(); return invite(event, type, "key-4", a).getResponse().getStatus(); }));
        go.countDown();
        for (var f : fs) assertThat(f.get()).isEqualTo(201);
        pool.shutdown();
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id = ?", Long.class, type)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT issued_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, type)).isEqualTo(1);
    }

    @Test
    void G05_malformedKeyIs400AndNoKeyKeepsLegacyBehaviour() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        assertThat(invite(event, type, "bad key!", email("g")).getResponse().getStatus()).isEqualTo(400);
        assertThat(invite(event, type, null, email("g")).getResponse().getStatus()).isEqualTo(201);
    }

    // ------------------------------------------------------------------------------------------------ WP10-06 status API
    @Test
    void S01_organizerSeesMaskedStatusOfItsOwnEventOnly() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 0, 5, 1);
        String guest = "nguyen.van@gmail.com";
        UUID ticket = guestTicket(event, type, guest);
        ticketNotifications.handleTicketIssued(new TicketIssuedEvent(UUID.randomUUID(), ticket, event, type, "N", guest, null, null, null, null));
        worker.runOnce();

        var ok = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications").with(org())).andReturn();
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        var items = body(ok).get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("recipient").asText()).isEqualTo("n***@g***.com");
        assertThat(items.get(0).get("status").asText()).isEqualTo("SENT");
        assertThat(ok.getResponse().getContentAsString()).doesNotContain(guest).doesNotContain("payload").doesNotContain("qr");

        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications").with(as(email("other"), "ORGANIZER"))).andReturn().getResponse().getStatus())
                .as("another organizer").isIn(403, 404);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications").with(buyer(email("b")))).andReturn().getResponse().getStatus())
                .as("plain user").isEqualTo(403);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications?status=BOGUS").with(org())).andReturn().getResponse().getStatus())
                .isEqualTo(400);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications?size=1000").with(org())).andReturn().getResponse().getStatus())
                .isEqualTo(400);
        assertThat(body(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications?status=FAILED").with(org())).andReturn()).get("total").asLong()).isZero();
    }

    @Test
    void N14_quotaIsEnforcedAtomicallyAcrossConcurrentInstances() throws Exception {
        for (int i = 0; i < 40; i++) {
            deliveries.enqueue("Q:" + UUID.randomUUID(), com.ticketing.notification.domain.NotificationType.TICKET_VOIDED, email("r"), null, null, Map.of(), null);
        }
        var pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<java.util.concurrent.Future<Integer>> fs = new ArrayList<>();
        for (int w = 0; w < 8; w++) {
            fs.add(pool.submit(() -> { go.await(); int n = 0; for (int i = 0; i < 5; i++) n += deliveries.claimDue(4, 120, 7, 100).size(); return n; }));
        }
        go.countDown();
        int total = 0;
        for (var f : fs) total += f.get();
        pool.shutdown();
        assertThat(total).as("8 instances x 5 passes x 4 rows asked, but the daily limit of 7 is shared").isEqualTo(7);
        assertThat(deliveries.quotaRoom(7, 100)).isZero();
    }

    @Test
    void N14b_securityMailsAreClaimedBeforeOlderTicketMailWhenTheQuotaLeavesRoomForOne() throws Exception {
        for (int i = 0; i < 3; i++) {
            deliveries.enqueue("P:" + UUID.randomUUID(), com.ticketing.notification.domain.NotificationType.TICKET_VOIDED, email("r"), null, null, Map.of(), null);
            tick(Duration.ofSeconds(1));
        }
        deliveries.enqueue("P:" + UUID.randomUUID(), com.ticketing.notification.domain.NotificationType.PASSWORD_RESET, email("sec"), null, null, Map.of(), null);
        tick(Duration.ofSeconds(1));
        var first = deliveries.claimDue(10, 120, 1, 100);   // quota leaves room for exactly one mail
        assertThat(first).hasSize(1);
        assertThat(first.get(0).type()).as("NOTIF-01: the password reset overtakes the older ticket mail").isEqualTo(com.ticketing.notification.domain.NotificationType.PASSWORD_RESET);
    }

    @Test
    void N15_organizerAndAdminMayReadStatusButAnotherOrganizerAndAUserMayNot() throws Exception {
        UUID event = publishedEvent();
        var get = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications");
        assertThat(mvc.perform(get.with(org())).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications")
                .with(as(email("adm"), "ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications")
                .with(as(email("o2"), "ORGANIZER"))).andReturn().getResponse().getStatus()).isIn(403, 404);
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/manage/events/" + event + "/notifications"))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
