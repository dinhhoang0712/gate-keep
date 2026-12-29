package com.ticketing.notification.application.service;

import com.ticketing.notification.application.port.EmailSenderPort.OutboundEmail;
import com.ticketing.notification.application.port.NotificationDeliveryPort.Due;
import com.ticketing.notification.application.port.TicketEmailSourcePort;
import com.ticketing.notification.infrastructure.qr.QrImageRenderer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;

/**
 * Turns a delivery row into an e-mail at SEND time, from current data. Returns a skip reason instead when the message is no longer
 * appropriate (ticket not ISSUED any more, event cancelled, offer expired). User-supplied text is HTML-escaped in HTML bodies.
 */
@Component
@RequiredArgsConstructor
public class NotificationRenderer {

    public record Rendered(OutboundEmail email, String skipReason) {
        static Rendered of(OutboundEmail e) {
            return new Rendered(e, null);
        }

        static Rendered skip(String reason) {
            return new Rendered(null, reason);
        }
    }

    private static final String QR_CID = "qrcode";

    private final TicketEmailSourcePort tickets;
    private final QrImageRenderer qr;
    private final Clock clock;
    private final com.ticketing.notification.application.port.TokenSealerPort sealer;

    @Value("${frontend.base-url:http://localhost:5173}")
    private String frontendBaseUrl;
    @Value("${notification.mail.verification.subject}")
    private String verificationSubject;
    @Value("${notification.mail.verification.link-template}")
    private String verificationLink;
    @Value("${notification.mail.password-reset.subject}")
    private String resetSubject;
    @Value("${notification.mail.password-reset.link-template}")
    private String resetLink;
    @Value("${notification.mail.ticket-issued.subject}")
    private String ticketSubject;
    @Value("${notification.mail.ticket-voided.subject}")
    private String voidedSubject;
    @Value("${notification.mail.waitlist-offered.subject}")
    private String waitlistSubject;
    @Value("${notification.mail.event-cancelled.subject:Reliable Event Ticketing: An event has been cancelled}")
    private String cancelledSubject;

    public Rendered render(Due d) {
        Map<String, String> p = d.payload();
        String name = StringUtils.hasText(p.get("name")) ? p.get("name") : "there";
        String key = d.deliveryId().toString();
        return switch (d.type()) {
            case EMAIL_VERIFICATION -> {
                String link = String.format(verificationLink, sealer.open("EMAIL_VERIFICATION",
                        d.dedupKey().substring("EMAIL_VERIFICATION:".length()), d.recipient(), p.get("token")));
                yield html(d, verificationSubject, MailLayout.page("Confirm your email address to finish creating your account.",
                        "Verify your email address",
                        MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                                + MailLayout.p("Thanks for signing up. Please confirm that this is your email address so you can buy tickets and receive them here.")
                                + MailLayout.button("Verify my email", link)
                                + MailLayout.muted("This link expires in 24 hours."),
                        "You received this because someone created an account with this address. If it was not you, you can safely ignore this email."), key);
            }
            case PASSWORD_RESET -> {
                String link = String.format(resetLink, sealer.open("PASSWORD_RESET",
                        d.dedupKey().substring("PASSWORD_RESET:".length()), d.recipient(), p.get("token")));
                yield html(d, resetSubject, MailLayout.page("Choose a new password for your account.",
                        "Reset your password",
                        MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                                + MailLayout.p("We received a request to reset your password. Use the button below to choose a new one.")
                                + MailLayout.button("Choose a new password", link)
                                + MailLayout.muted("This link expires in 1 hour."),
                        "If you did not request this, you can safely ignore this email - your password will not change."), key);
            }
            case TICKET_ISSUED, TICKET_RESEND -> ticket(d, name);
            case TICKET_VOIDED -> {
                String what = switch (String.valueOf(p.get("status"))) {
                    case "REFUNDED" -> "has been refunded";
                    case "TRANSFERRED" -> "has been transferred to another account";
                    default -> "has been cancelled";
                };
                String reason = StringUtils.hasText(p.get("reason")) ? p.get("reason") : "no reason given";
                yield html(d, voidedSubject, MailLayout.page("Your ticket " + what + ".",
                        "Your ticket has changed",
                        MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                                + MailLayout.p("Your ticket " + MailLayout.esc(what) + ". The QR code you received earlier is no longer valid at the gate.")
                                + MailLayout.facts("Status", what, "Reason", reason)
                                + MailLayout.muted("Any refund is handled separately; its progress is shown on your ticket page."),
                        "You received this because the ticket belongs to this email address."), key);
            }
            case WAITLIST_OFFERED -> {
                String link = frontendBaseUrl + "/checkout/" + p.get("reservationId");
                String until = StringUtils.hasText(p.get("expiresAt")) ? p.get("expiresAt") : "a few minutes";
                int count = Integer.parseInt(p.getOrDefault("ticketCount", "1"));
                yield html(d, waitlistSubject, MailLayout.page("Tickets are being held for you for a short time.",
                        "Good news - tickets are available",
                        MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                                + MailLayout.p("A spot opened up for an event you were waiting for. We are holding the tickets for you - complete your purchase before the hold ends.")
                                + MailLayout.facts("Event", p.getOrDefault("eventName", ""), "Tickets", String.valueOf(count), "Held until", until)
                                + MailLayout.button("Complete my purchase", link),
                        "You received this because you joined the waitlist. If you no longer want the tickets, ignore this email and the hold will expire."), key);
            }
            case EVENT_CANCELLED -> {
                String reason = StringUtils.hasText(p.get("reason")) ? p.get("reason") : "no reason given";
                yield html(d, cancelledSubject, MailLayout.page("An event you have a ticket for has been cancelled.",
                        "An event has been cancelled",
                        MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                                + MailLayout.p("We are sorry to let you know that the event below has been cancelled by its organizer.")
                                + MailLayout.facts("Event", p.getOrDefault("eventName", ""), "Reason", reason)
                                + MailLayout.muted("If you paid for a ticket, any refund is handled separately and its progress is shown on your ticket page."),
                        "You received this because you hold a ticket for this event."), key);
            }
        };
    }

    private static Rendered html(Due d, String subject, String body, String idempotencyKey) {
        return Rendered.of(new OutboundEmail(d.recipient(), subject, body, true, null, null, idempotencyKey));
    }

    private Rendered ticket(Due d, String name) {
        Optional<TicketEmailSourcePort.TicketMailView> view = d.ticketId() == null ? Optional.empty() : tickets.find(d.ticketId());
        if (view.isEmpty()) {
            return Rendered.skip("TICKET_NOT_FOUND");
        }
        var t = view.get();
        if (!"ISSUED".equals(t.ticketStatus()) || !StringUtils.hasText(t.qrPayload())) {
            return Rendered.skip("TICKET_NOT_ISSUED");
        }
        if ("CANCELLED".equals(t.eventStatus())) {
            return Rendered.skip("EVENT_CANCELLED");
        }
        String content = MailLayout.p("Hi " + MailLayout.esc(name) + ",")
                + MailLayout.p("Your ticket is confirmed. Show the QR code below at the entrance - it works once, so please do not share it.")
                + MailLayout.facts("Event", t.eventName(), "When", MailLayout.when(t.startsAt()), "Where", t.venue())
                + MailLayout.qr(QR_CID)
                + MailLayout.muted("Can't see the code? Open My tickets in your account to show it from there.");
        String body = MailLayout.page("Your ticket for " + t.eventName() + " is confirmed - QR code inside.",
                "You're in! Ticket confirmed", content,
                "You received this because a ticket was issued to this email address.");
        return Rendered.of(new OutboundEmail(d.recipient(), ticketSubject, body, true, QR_CID, qr.renderPng(t.qrPayload()),
                d.deliveryId().toString()));
    }
}
