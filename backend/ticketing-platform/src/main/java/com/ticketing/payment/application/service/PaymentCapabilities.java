package com.ticketing.payment.application.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Server-controlled payment capability registry (D-11). MOCK and VNPay coexist; the client never chooses an environment and a method
 * is only usable when this class says the caller can initiate it. FREE is not a method: it is the outcome of an authoritative zero total.
 *
 * <p>Independent switches (explicit property wins; the legacy {@code ticketing.payment.provider} is only a compatibility fallback):
 * <pre>
 *   ticketing.payment.mock.enabled                    MOCK can be initiated at all          (fallback: provider != vnpay)
 *   ticketing.payment.mock.customer-checkout-enabled  MOCK is offered to every buyer        (fallback: provider != vnpay)
 *   ticketing.payment.mock.authorized-accounts        comma separated e-mails allowed to initiate MOCK even when it is not customer facing
 *   ticketing.payment.vnpay.enabled                   VNPay beans (IPN, sync, lookup, refund, recovery) exist (fallback: provider == vnpay)
 *   ticketing.payment.vnpay.initiation-enabled        new VNPay checkouts                   (default false)
 *   ticketing.payment.vnpay.recovery-enabled          scheduled provider reconciliation     (default false)
 *   ticketing.payment.vnpay.environment               VNPAY_SANDBOX | VNPAY_PRODUCTION
 * </pre>
 * Production (VNPAY_PRODUCTION) refuses to start with MOCK or forceOutcome enabled.
 */
@Component
@Slf4j
public class PaymentCapabilities {

    /** Shared by every VNPay-only bean so the bean set and these capabilities can never disagree. */
    public static final String VNPAY_ENABLED_EXPRESSION =
            "'${ticketing.payment.vnpay.enabled:}'.equalsIgnoreCase('true') or ('${ticketing.payment.vnpay.enabled:}' == '' "
                    + "and '${ticketing.payment.provider:mock}'.equalsIgnoreCase('vnpay'))";

    public static final String PURPOSE_CUSTOMER = "CUSTOMER";
    public static final String PURPOSE_TEST = "TEST";

    public record Method(String code, boolean enabled, String environment, String purpose) {
    }

    public record Snapshot(List<Method> methods, boolean freeOrdersSupported, boolean vnpayRecoveryEnabled) {
    }

    private final boolean vnpayEnabled;
    private final boolean mockEnabled;
    private final boolean mockCustomerCheckout;
    private final Set<String> mockAuthorizedAccounts;
    private final boolean vnpayInitiationEnabled;
    private final boolean vnpayRecoveryEnabled;
    private final String vnpayEnvironment;

    public PaymentCapabilities(Environment env) {
        boolean legacyVnpay = "vnpay".equalsIgnoreCase(env.getProperty("ticketing.payment.provider", "mock"));
        this.vnpayEnabled = flag(env, "ticketing.payment.vnpay.enabled", legacyVnpay);
        this.mockEnabled = flag(env, "ticketing.payment.mock.enabled", !legacyVnpay);
        this.mockCustomerCheckout = flag(env, "ticketing.payment.mock.customer-checkout-enabled", !legacyVnpay);
        this.mockAuthorizedAccounts = Arrays.stream(env.getProperty("ticketing.payment.mock.authorized-accounts", "").split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.vnpayInitiationEnabled = flag(env, "ticketing.payment.vnpay.initiation-enabled", false);
        this.vnpayRecoveryEnabled = flag(env, "ticketing.payment.vnpay.recovery-enabled", false);
        this.vnpayEnvironment = env.getProperty("ticketing.payment.vnpay.environment", "VNPAY_SANDBOX");
        if (!"VNPAY_SANDBOX".equals(vnpayEnvironment) && !"VNPAY_PRODUCTION".equals(vnpayEnvironment)) {
            throw new IllegalStateException("ticketing.payment.vnpay.environment must be VNPAY_SANDBOX or VNPAY_PRODUCTION");
        }
        boolean forceOutcome = flag(env, "ticketing.payment.allow-force-outcome", false);
        if ("VNPAY_PRODUCTION".equals(vnpayEnvironment) && (mockEnabled || forceOutcome)) {
            throw new IllegalStateException("Production payment configuration must disable MOCK initiation "
                    + "(ticketing.payment.mock.enabled) and ticketing.payment.allow-force-outcome");
        }
        if (env.getProperty("TICKETING_PAYMENT_PROVIDER") != null) {
            log.warn("TICKETING_PAYMENT_PROVIDER is deprecated: it is only a fallback for the explicit ticketing.payment.mock.* and "
                    + "ticketing.payment.vnpay.* capability properties, which take precedence when set.");
        }
        log.info("Payment capabilities: mock(enabled={}, customerCheckout={}, authorizedAccounts={}), vnpay(enabled={}, initiation={}, "
                        + "recovery={}, environment={})", mockEnabled, mockCustomerCheckout, mockAuthorizedAccounts.size(), vnpayEnabled,
                vnpayInitiationEnabled, vnpayRecoveryEnabled, vnpayEnvironment);
    }

    private static boolean flag(Environment env, String key, boolean fallback) {
        String raw = env.getProperty(key);
        return raw == null || raw.isBlank() ? fallback : Boolean.parseBoolean(raw.trim());
    }

    public boolean vnpayEnabled() {
        return vnpayEnabled;
    }

    /** MOCK can be initiated by this caller: enabled, and either offered to everyone or the caller is explicitly authorized. */
    public boolean mockInitiationAllowedFor(String email) {
        return mockEnabled && (mockCustomerCheckout || isAuthorizedMockAccount(email));
    }

    private boolean isAuthorizedMockAccount(String email) {
        return email != null && mockAuthorizedAccounts.contains(email.trim().toLowerCase(Locale.ROOT));
    }

    public boolean mockEnabled() {
        return mockEnabled;
    }

    public boolean vnpayInitiationEnabled() {
        return vnpayEnabled && vnpayInitiationEnabled;
    }

    public boolean vnpayRecoveryEnabled() {
        return vnpayEnabled && vnpayRecoveryEnabled;
    }

    public String vnpayEnvironment() {
        return vnpayEnvironment;
    }

    /** What this caller can actually start, VNPay first (primary customer-facing method). */
    public Snapshot snapshotFor(String email) {
        List<Method> methods = new ArrayList<>();
        if (vnpayInitiationEnabled()) {
            methods.add(new Method("VNPAY", true, vnpayEnvironment, PURPOSE_CUSTOMER));
        }
        if (mockInitiationAllowedFor(email)) {
            methods.add(new Method("MOCK", true, "MOCK_SIMULATED", mockCustomerCheckout ? PURPOSE_CUSTOMER : PURPOSE_TEST));
        }
        return new Snapshot(List.copyOf(methods), true, vnpayRecoveryEnabled());
    }
}
