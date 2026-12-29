package com.ticketing.notification;

import com.ticketing.notification.application.service.MailFailureClassifier;
import com.ticketing.notification.application.service.MailFailureClassifier.Kind;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class MailFailureClassifierTest {
    @Test
    void authenticationIsPermanent() {
        assertThat(MailFailureClassifier.classify(new MailAuthenticationException("535 auth")).kind()).isEqualTo(Kind.PERMANENT);
    }

    @Test
    void quotaAndRateLimitAreQuota() {
        assertThat(MailFailureClassifier.classify(new MailSendException("429 Too many requests")).kind()).isEqualTo(Kind.QUOTA);
        assertThat(MailFailureClassifier.classify(new MailSendException("daily quota exceeded")).kind()).isEqualTo(Kind.QUOTA);
    }

    @Test
    void invalidSenderIsPermanent() {
        assertThat(MailFailureClassifier.classify(new MailSendException("The domain is not verified")).kind()).isEqualTo(Kind.PERMANENT);
    }

    @Test
    void timeoutIsAmbiguousAndConnectionRefusedIsTransient() {
        assertThat(MailFailureClassifier.classify(new MailSendException("x", new SocketTimeoutException("Read timed out"))).kind())
                .isEqualTo(Kind.AMBIGUOUS);
        assertThat(MailFailureClassifier.classify(new MailSendException("Mail server connection failed: Connection refused")).kind())
                .isEqualTo(Kind.TRANSIENT);
    }

    @Test
    void sanitizeRemovesAddressesAndKeys() {
        String s = MailFailureClassifier.sanitize(new MailSendException("rejected buyer@x.io using re_abcdef123456"));
        assertThat(s).doesNotContain("buyer@x.io").doesNotContain("re_abcdef123456");
    }
}
