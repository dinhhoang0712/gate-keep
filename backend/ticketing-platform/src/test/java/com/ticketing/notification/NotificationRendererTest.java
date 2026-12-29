package com.ticketing.notification;

import com.ticketing.notification.application.port.EmailSenderPort.OutboundEmail;
import com.ticketing.notification.application.port.NotificationDeliveryPort.Due;
import com.ticketing.notification.application.port.TicketEmailSourcePort;
import com.ticketing.notification.application.port.TicketEmailSourcePort.TicketMailView;
import com.ticketing.notification.application.port.TokenSealerPort;
import com.ticketing.notification.application.service.NotificationRenderer;
import com.ticketing.notification.domain.NotificationType;
import com.ticketing.notification.infrastructure.qr.QrImageRenderer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The HTML mails: escaping of user text, the links/QR they must carry, and (optionally) preview files for a visual check. */
class NotificationRendererTest {

    private static final UUID TICKET = UUID.randomUUID();
    private final TokenSealerPort sealer = new TokenSealerPort() {
        public String seal(String purpose, String eventId, String email, String rawToken) {
            return rawToken;
        }

        public String open(String purpose, String eventId, String email, String sealed) {
            return sealed;
        }
    };
    private final TicketEmailSourcePort tickets = id -> Optional.of(new TicketMailView(id, "ISSUED", "QR-PAYLOAD",
            "Night <b>Live</b> 2027", "Opera House & Co", Instant.parse("2027-01-10T09:09:02Z"), "PUBLISHED"));
    private final NotificationRenderer renderer = renderer();

    private NotificationRenderer renderer() {
        var r = new NotificationRenderer(tickets, new QrImageRenderer(), Clock.systemUTC(), sealer);
        ReflectionTestUtils.setField(r, "frontendBaseUrl", "http://localhost:5173");
        ReflectionTestUtils.setField(r, "verificationSubject", "Verify");
        ReflectionTestUtils.setField(r, "verificationLink", "http://localhost:5173/verify-email?token=%s");
        ReflectionTestUtils.setField(r, "resetSubject", "Reset");
        ReflectionTestUtils.setField(r, "resetLink", "http://localhost:5173/reset-password?token=%s");
        ReflectionTestUtils.setField(r, "ticketSubject", "Ticket");
        ReflectionTestUtils.setField(r, "voidedSubject", "Voided");
        ReflectionTestUtils.setField(r, "waitlistSubject", "Waitlist");
        ReflectionTestUtils.setField(r, "cancelledSubject", "Cancelled");
        return r;
    }

    private Due due(NotificationType type, Map<String, String> payload) {
        UUID id = UUID.randomUUID();
        return new Due(id, type.name() + ":" + id, type, "buyer@example.test", UUID.randomUUID(), TICKET, payload, 0, null);
    }

    private OutboundEmail render(NotificationType type, Map<String, String> payload) {
        var out = renderer.render(due(type, payload));
        assertThat(out.skipReason()).isNull();
        assertThat(out.email().html()).isTrue();
        return out.email();
    }

    @Test
    void everyMailIsAHtmlDocumentAndEscapesUserText() {
        var evil = Map.of("name", "<script>x</script>", "reason", "<i>venue</i> closed", "eventName", "A & B <b>", "token", "tok-123",
                "reservationId", "res-1", "ticketCount", "2", "expiresAt", "10:30", "status", "REFUNDED");
        for (NotificationType t : NotificationType.values()) {
            String body = render(t, evil).body();
            assertThat(body).startsWith("<!DOCTYPE html>").contains("</html>").doesNotContain("<script>").doesNotContain("<i>venue</i>");
            preview(t.name(), body);
        }
    }

    @Test
    void verificationAndResetCarryTheirLink() {
        assertThat(render(NotificationType.EMAIL_VERIFICATION, Map.of("name", "An", "token", "tok-1")).body())
                .contains("href=\"http://localhost:5173/verify-email?token=tok-1\"");
        assertThat(render(NotificationType.PASSWORD_RESET, Map.of("name", "An", "token", "tok-2")).body())
                .contains("href=\"http://localhost:5173/reset-password?token=tok-2\"");
    }

    @Test
    void ticketMailEmbedsTheQrAndEscapesEventData() {
        OutboundEmail mail = render(NotificationType.TICKET_ISSUED, Map.of("name", "An"));
        assertThat(mail.inlineImage()).isNotEmpty();
        assertThat(mail.inlineContentId()).isEqualTo("qrcode");
        assertThat(mail.body()).contains("cid:qrcode").contains("Night &lt;b&gt;Live&lt;/b&gt; 2027").contains("Opera House &amp; Co")
                .contains("10/01/2027").doesNotContain("<b>Live</b>");
    }

    @Test
    void voidedMailKeepsItsWordingPerStatus() {
        assertThat(render(NotificationType.TICKET_VOIDED, Map.of("name", "An", "status", "REFUNDED", "reason", "venue closed")).body())
                .contains("has been refunded").contains("venue closed");
        assertThat(render(NotificationType.TICKET_VOIDED, Map.of("name", "An", "status", "CANCELLED", "reason", "x")).body())
                .contains("has been cancelled").doesNotContain("has been refunded");
    }

    /** Set -Dmail.preview.dir=<dir> to write one .html file per mail type for looking at them in a browser. */
    private void preview(String name, String body) {
        String dir = System.getProperty("mail.preview.dir");
        if (dir == null) {
            return;
        }
        try {
            Files.createDirectories(Path.of(dir));
            Files.writeString(Path.of(dir, name + ".html"), body.replace("cid:qrcode", "data:image/png;base64,"
                    + java.util.Base64.getEncoder().encodeToString(new QrImageRenderer().renderPng("PREVIEW"))));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
