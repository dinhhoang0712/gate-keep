package com.ticketing.notification.application.service;

import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Builds the HTML shell shared by every e-mail: one 600px column, table layout and inline styles only (mail clients ignore
 * stylesheets), brand colours taken from the web app. Every caller-supplied string is HTML-escaped here, so a template can never
 * be broken or injected by an event name, reason or holder name. Pure functions, no state.
 */
final class MailLayout {

    private static final String BRAND = "#0a4f60";
    private static final String BRAND_DARK = "#072f39";
    private static final String ACCENT = "#e5a019";
    private static final String INK = "#1d2b30";
    private static final String MUTED = "#5d6b72";
    private static final String PAPER = "#f4f1ea";
    private static final String LINE = "#e3ded3";
    private static final String FONT = "-apple-system,'Segoe UI',Roboto,'Helvetica Neue',Arial,sans-serif";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy 'at' HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private MailLayout() {
    }

    static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }

    /** "Sunday, 10/01/2027 at 16:09 (GMT+7)" - events are local to Vietnam. */
    static String when(Instant at) {
        return at == null ? "" : WHEN.format(at) + " (GMT+7)";
    }

    /** A paragraph of body copy. {@code html} must already be escaped. */
    static String p(String html) {
        return "<p style=\"margin:0 0 16px;font-size:16px;line-height:26px;color:" + INK + ";\">" + html + "</p>";
    }

    static String muted(String html) {
        return "<p style=\"margin:0 0 12px;font-size:13px;line-height:20px;color:" + MUTED + ";\">" + html + "</p>";
    }

    /** A rounded call-to-action button (bulletproof: a link styled as a block, no image). */
    static String button(String label, String url) {
        return "<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" style=\"margin:8px 0 24px;\"><tr>"
                + "<td align=\"center\" bgcolor=\"" + BRAND + "\" style=\"border-radius:8px;\">"
                + "<a href=\"" + esc(url) + "\" style=\"display:inline-block;padding:14px 28px;font-family:" + FONT
                + ";font-size:16px;font-weight:700;color:#ffffff;text-decoration:none;border-radius:8px;\">" + esc(label) + "</a>"
                + "</td></tr></table>"
                + muted("If the button does not work, copy this link into your browser:<br><a href=\"" + esc(url)
                + "\" style=\"color:" + BRAND + ";word-break:break-all;\">" + esc(url) + "</a>");
    }

    /** A highlighted facts box: label/value rows (values escaped here). */
    static String facts(String... labelValue) {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i + 1 < labelValue.length; i += 2) {
            if (!StringUtils.hasText(labelValue[i + 1])) {
                continue;
            }
            rows.append("<tr><td style=\"padding:6px 0;font-size:12px;letter-spacing:.06em;text-transform:uppercase;color:").append(MUTED)
                    .append(";width:96px;vertical-align:top;\">").append(esc(labelValue[i]))
                    .append("</td><td style=\"padding:6px 0;font-size:15px;line-height:22px;color:").append(INK)
                    .append(";font-weight:600;\">").append(esc(labelValue[i + 1])).append("</td></tr>");
        }
        return "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" style=\"margin:0 0 20px;"
                + "background:" + PAPER + ";border-radius:10px;border-left:4px solid " + ACCENT + ";\"><tr><td style=\"padding:14px 18px;\">"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\">" + rows + "</table>"
                + "</td></tr></table>";
    }

    /** The QR image on a white tile, centred, referencing the inline part {@code cid}. */
    static String qr(String cid) {
        return "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" style=\"margin:4px 0 20px;\"><tr>"
                + "<td align=\"center\"><table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\"><tr>"
                + "<td align=\"center\" bgcolor=\"#ffffff\" style=\"padding:16px;border:2px solid " + INK + ";border-radius:12px;\">"
                + "<img src=\"cid:" + esc(cid) + "\" width=\"220\" height=\"220\" alt=\"Ticket QR code\" style=\"display:block;width:220px;height:220px;border:0;\">"
                + "</td></tr></table></td></tr></table>";
    }

    /**
     * @param preheader the grey preview line shown next to the subject in the inbox (kept out of the visible body)
     * @param heading   the headline inside the card
     * @param content   already-built, already-escaped HTML for the card body
     * @param footer    a short reason the recipient got this mail (escaped here)
     */
    static String page(String preheader, String heading, String content, String footer) {
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"color-scheme\" content=\"light\">"
                + "<title>" + esc(heading) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:" + PAPER + ";font-family:" + FONT + ";\">"
                + "<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;color:" + PAPER + ";\">" + esc(preheader) + "</div>"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" bgcolor=\"" + PAPER + "\"><tr>"
                + "<td align=\"center\" style=\"padding:32px 12px;\">"
                + "<table role=\"presentation\" width=\"600\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" style=\"width:100%;max-width:600px;\">"
                // brand bar
                + "<tr><td bgcolor=\"" + BRAND_DARK + "\" style=\"padding:20px 28px;border-radius:14px 14px 0 0;\">"
                + "<span style=\"font-size:20px;font-weight:800;letter-spacing:.02em;color:#ffffff;\">Event<span style=\"color:" + ACCENT + ";\">Hub</span></span>"
                + "<span style=\"float:right;font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:#99d3de;line-height:28px;\">Reliable ticketing</span>"
                + "</td></tr>"
                // card
                + "<tr><td bgcolor=\"#ffffff\" style=\"padding:32px 28px 16px;border-left:1px solid " + LINE + ";border-right:1px solid " + LINE + ";\">"
                + "<h1 style=\"margin:0 0 20px;font-size:26px;line-height:32px;color:" + BRAND_DARK + ";\">" + esc(heading) + "</h1>"
                + content
                + "</td></tr>"
                // footer
                + "<tr><td bgcolor=\"#ffffff\" style=\"padding:16px 28px 28px;border:1px solid " + LINE + ";border-top:0;border-radius:0 0 14px 14px;\">"
                + "<hr style=\"border:0;border-top:1px solid " + LINE + ";margin:0 0 16px;\">"
                + muted(esc(footer))
                + "<p style=\"margin:0;font-size:12px;color:" + MUTED + ";\">Reliable Event Ticketing &middot; this message was sent automatically, please do not reply.</p>"
                + "</td></tr>"
                + "</table></td></tr></table></body></html>";
    }
}
