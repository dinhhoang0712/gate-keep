package com.ticketing.notification.infrastructure.mail;

import com.ticketing.notification.application.port.EmailSenderPort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** SMTP adapter over {@link JavaMailSender}. The provider (Resend, Mailtrap, a capture server...) is chosen purely by spring.mail.*. */
@Component
@RequiredArgsConstructor
public class JavaMailSenderAdapter implements EmailSenderPort {

    static final String IDEMPOTENCY_HEADER = "Resend-Idempotency-Key";

    private final JavaMailSender javaMailSender;

    @Value("${notification.mail.from}")
    private String fromAddress;

    @Value("${notification.mail.reply-to:}")
    private String replyTo;

    @Override
    public void send(OutboundEmail email) {
        javaMailSender.send(mimeMessage -> {
            boolean multipart = email.inlineImage() != null;
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, multipart, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            if (!replyTo.isBlank()) {
                helper.setReplyTo(replyTo);
            }
            helper.setTo(email.to());
            helper.setSubject(email.subject());
            helper.setText(email.body(), email.html());
            if (multipart) {
                helper.addInline(email.inlineContentId(), new ByteArrayResource(email.inlineImage()), "image/png");
            }
            if (email.idempotencyKey() != null) {
                mimeMessage.setHeader(IDEMPOTENCY_HEADER, email.idempotencyKey());
            }
        });
    }
}
