package com.ticketing.notification.application.service;

import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;

import java.net.SocketTimeoutException;
import java.util.Locale;

/** Decides what a failed SMTP hand-off means for retry. */
public final class MailFailureClassifier {

    public enum Kind {
        /** Will not succeed by retrying (bad credentials, invalid address/sender, rejected content). */
        PERMANENT,
        /** Provider said slow down / daily or monthly quota. Retried on the normal schedule only, never in a loop. */
        QUOTA,
        /** Connection-level or 4xx failure: the message was not accepted. */
        TRANSIENT,
        /** We cannot tell whether the provider accepted it (timeout / reset after data was sent). */
        AMBIGUOUS
    }

    public record Result(Kind kind, String code) {
    }

    private MailFailureClassifier() {
    }

    public static Result classify(Throwable t) {
        if (t instanceof MailAuthenticationException) {
            return new Result(Kind.PERMANENT, "SMTP_AUTH");
        }
        if (t instanceof MailParseException || t instanceof MailPreparationException) {
            return new Result(Kind.PERMANENT, "MAIL_INVALID");
        }
        StringBuilder all = new StringBuilder();
        for (Throwable c = t; c != null && all.length() < 2000; c = c.getCause() == c ? null : c.getCause()) {
            all.append(' ').append(c.getClass().getSimpleName()).append(' ').append(String.valueOf(c.getMessage()));
        }
        String m = all.toString().toLowerCase(Locale.ROOT);
        if (m.contains("429") || m.contains("rate limit") || m.contains("rate_limit") || m.contains("too many requests")
                || m.contains("quota") || m.contains("daily limit")) {
            return new Result(Kind.QUOTA, "SMTP_QUOTA");
        }
        if (m.contains("invalid sender") || m.contains("domain is not verified") || m.contains("not verified")
                || m.contains("invalid address") || m.contains("invalid from") || m.contains(" 550 ") || m.contains(" 553 ")
                || m.contains(" 554 ") || m.contains("535")) {
            return new Result(Kind.PERMANENT, "SMTP_REJECTED");
        }
        if (isTimeout(t) || m.contains("connection reset") || m.contains("broken pipe") || m.contains("timed out")) {
            return new Result(Kind.AMBIGUOUS, "SMTP_TIMEOUT");
        }
        return new Result(Kind.TRANSIENT, "SMTP_TRANSIENT");
    }

    private static boolean isTimeout(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** Never persist an address or secret echoed back in a provider error message. */
    public static String sanitize(Throwable t) {
        String s = t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage());
        return s.replaceAll("[\\w.+-]+@[\\w.-]+", "<email>").replaceAll("re_[A-Za-z0-9_]{8,}", "<key>").replaceAll("\\s+", " ");
    }
}
