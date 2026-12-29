package com.ticketing.notification;

import com.ticketing.notification.application.service.MailSafetyPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MailSafetyPolicyTest {

    private MailSafetyPolicy policy(MockEnvironment env, String mode, List<String> allow, boolean any) {
        var p = new MailSafetyPolicy(env);
        ReflectionTestUtils.setField(p, "mode", mode);
        ReflectionTestUtils.setField(p, "captureHosts", List.of("localhost", "127.0.0.1"));
        ReflectionTestUtils.setField(p, "allowlist", allow);
        ReflectionTestUtils.setField(p, "allowAnyRecipient", any);
        return p;
    }

    private MockEnvironment live() {
        return new MockEnvironment().withProperty("spring.mail.host", "smtp.resend.com").withProperty("spring.mail.username", "resend")
                .withProperty("spring.mail.password", "x").withProperty("spring.mail.properties.mail.smtp.starttls.required", "true");
    }

    @Test
    void captureRefusesToStartWithARealHost() {
        var p = policy(new MockEnvironment().withProperty("spring.mail.host", "smtp.resend.com"), "CAPTURE", List.of(), false);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(p, "validate")).hasMessageContaining("CAPTURE");
    }

    @Test
    void captureAcceptsLocalHostAndAnyRecipient() {
        var p = policy(new MockEnvironment().withProperty("spring.mail.host", "localhost"), "CAPTURE", List.of(), false);
        ReflectionTestUtils.invokeMethod(p, "validate");
        assertThat(p.refusal("anyone@example.com")).isNull();
    }

    @Test
    void liveRequiresStarttlsCredentialsAndAllowlist() {
        var noTls = new MockEnvironment().withProperty("spring.mail.host", "smtp.resend.com").withProperty("spring.mail.username", "resend")
                .withProperty("spring.mail.password", "x");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(policy(noTls, "SMTP", List.of("a@b.io"), false), "validate"))
                .hasMessageContaining("STARTTLS");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(policy(live(), "SMTP", List.of(), false), "validate"))
                .hasMessageContaining("allowlist");
        ReflectionTestUtils.invokeMethod(policy(live(), "SMTP", List.of("owner@real.io"), false), "validate");
    }

    @Test
    void liveOnlyMailsAllowedNonReservedRecipients() {
        var p = policy(live(), "SMTP", List.of("owner@real.io", "x@example.com"), false);
        assertThat(p.refusal("owner@real.io")).isNull();
        assertThat(p.refusal("OWNER@real.io")).isNull();
        assertThat(p.refusal("other@real.io")).isEqualTo("RECIPIENT_NOT_ALLOWED");
        assertThat(p.refusal("x@example.com")).isEqualTo("RECIPIENT_RESERVED_DOMAIN");
        assertThat(p.refusal("a@qa.test")).isEqualTo("RECIPIENT_RESERVED_DOMAIN");
    }
}
