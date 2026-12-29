package com.ticketing.notification.application.service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Two operating modes, chosen by notification.mail.mode:
 * <ul><li>CAPTURE (default): SMTP host must be a local/sandbox capture host - refuses to start otherwise, so nothing leaves the machine.</li>
 * <li>SMTP: real provider. Requires credentials, mandatory STARTTLS and an explicit recipient allowlist (or an explicit allow-any flag),
 * and never mails reserved/synthetic domains.</li></ul>
 * Secrets are only checked for presence; their values are never logged.
 */
@Component
@Slf4j
public class MailSafetyPolicy {

    private static final Set<String> RESERVED_DOMAINS = Set.of("example.com", "example.org", "example.net");
    private static final List<String> RESERVED_SUFFIXES = List.of(".test", ".invalid", ".local", ".localhost", ".example");

    private final Environment env;
    @Value("${notification.mail.mode:CAPTURE}")
    private String mode;
    @Value("${notification.mail.capture-hosts:localhost,127.0.0.1,::1,mailpit,mailhog,host.docker.internal,sandbox.smtp.mailtrap.io}")
    private List<String> captureHosts;
    @Value("${notification.mail.recipient-allowlist:}")
    private List<String> allowlist;
    @Value("${notification.mail.allow-any-recipient:false}")
    private boolean allowAnyRecipient;

    public MailSafetyPolicy(Environment env) {
        this.env = env;
    }

    public boolean liveMode() {
        return "SMTP".equalsIgnoreCase(mode);
    }

    @PostConstruct
    void validate() {
        String host = env.getProperty("spring.mail.host", "");
        if (liveMode()) {
            require(!host.isBlank(), "spring.mail.host");
            require(!env.getProperty("spring.mail.username", "").isBlank(), "spring.mail.username (MAIL_USERNAME)");
            require(!env.getProperty("spring.mail.password", "").isBlank(), "spring.mail.password (MAIL_PASSWORD)");
            require("true".equalsIgnoreCase(env.getProperty("spring.mail.properties.mail.smtp.starttls.required", "false")),
                    "STARTTLS must be required (MAIL_STARTTLS_REQUIRED=true)");
            require(allowAnyRecipient || !allowlist.stream().filter(s -> !s.isBlank()).toList().isEmpty(),
                    "notification.mail.recipient-allowlist (or explicit allow-any-recipient)");
            log.warn("E-mail mode SMTP: messages leave the system via {} (credentials configured, not shown)", host);
        } else {
            require(captureHosts.stream().anyMatch(h -> h.trim().equalsIgnoreCase(host)),
                    "CAPTURE mode requires a capture/sandbox SMTP host, but spring.mail.host='" + host + "' is not one (set notification.mail.mode=SMTP deliberately to send for real)");
            log.info("E-mail mode CAPTURE via {}", host);
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) {
            throw new IllegalStateException("Unsafe or incomplete mail configuration: " + what);
        }
    }

    /** Null when the recipient may be mailed, otherwise the skip reason. Capture mode accepts anyone: nothing leaves the host. */
    public String refusal(String recipient) {
        if (!liveMode()) {
            return null;
        }
        String r = recipient.trim().toLowerCase(Locale.ROOT);
        String domain = r.substring(r.indexOf('@') + 1);
        if (RESERVED_DOMAINS.contains(domain) || RESERVED_SUFFIXES.stream().anyMatch(domain::endsWith)) {
            return "RECIPIENT_RESERVED_DOMAIN";
        }
        if (!allowAnyRecipient && Arrays.stream(allowlist.toArray(new String[0])).noneMatch(a -> a.trim().equalsIgnoreCase(r))) {
            return "RECIPIENT_NOT_ALLOWED";
        }
        return null;
    }
}
