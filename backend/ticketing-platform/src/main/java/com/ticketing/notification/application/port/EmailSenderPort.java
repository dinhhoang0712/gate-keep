package com.ticketing.notification.application.port;

/** Output port for handing one e-mail to the configured SMTP provider. Provider-neutral: no provider name lives above the adapter. */
public interface EmailSenderPort {

    /**
     * @param idempotencyKey stable per delivery row; the adapter forwards it as a provider idempotency header. It narrows (never
     *                       removes) the duplicate window after an ambiguous outcome and is not a substitute for the DB row.
     * @param inlineImage    optional PNG referenced from an HTML body as {@code cid:inlineContentId}
     */
    record OutboundEmail(String to, String subject, String body, boolean html,
                         String inlineContentId, byte[] inlineImage, String idempotencyKey) {
        public static OutboundEmail text(String to, String subject, String body, String idempotencyKey) {
            return new OutboundEmail(to, subject, body, false, null, null, idempotencyKey);
        }
    }

    /** Returns normally only when the provider ACCEPTED the message. Acceptance is not inbox delivery. */
    void send(OutboundEmail email);
}
