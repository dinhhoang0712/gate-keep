package com.ticketing.payment.application.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D-11 configuration model: independent capabilities, deterministic precedence, legacy fallback, production safety. */
class PaymentCapabilitiesTest {

    private static PaymentCapabilities of(MockEnvironment env) {
        return new PaymentCapabilities(env);
    }

    @Test
    void withNoConfigurationOnlyMockIsOfferedAndVnpayIsOff() {
        var c = of(new MockEnvironment());
        assertThat(c.vnpayEnabled()).isFalse();
        assertThat(c.vnpayInitiationEnabled()).isFalse();
        assertThat(c.mockInitiationAllowedFor("a@x.test")).isTrue();
        assertThat(c.snapshotFor("a@x.test").methods()).extracting(PaymentCapabilities.Method::code).containsExactly("MOCK");
    }

    @Test
    void legacyProviderMockAndVnpayStillMeanWhatTheyAlwaysMeant() {
        var legacyMock = of(new MockEnvironment().withProperty("ticketing.payment.provider", "mock"));
        assertThat(legacyMock.vnpayEnabled()).isFalse();
        assertThat(legacyMock.mockInitiationAllowedFor("a@x.test")).isTrue();

        var legacyVnpay = of(new MockEnvironment().withProperty("ticketing.payment.provider", "vnpay"));
        assertThat(legacyVnpay.vnpayEnabled()).isTrue();
        assertThat(legacyVnpay.vnpayInitiationEnabled()).as("initiation stays off until explicitly enabled").isFalse();
        assertThat(legacyVnpay.mockInitiationAllowedFor("a@x.test")).isFalse();
        assertThat(legacyVnpay.snapshotFor("a@x.test").methods()).isEmpty();
    }

    @Test
    void explicitPropertiesWinOverTheLegacyProviderSoBothMethodsCanCoexist() {
        var c = of(new MockEnvironment().withProperty("ticketing.payment.provider", "mock")
                .withProperty("ticketing.payment.vnpay.enabled", "true").withProperty("ticketing.payment.vnpay.initiation-enabled", "true")
                .withProperty("ticketing.payment.mock.customer-checkout-enabled", "false")
                .withProperty("ticketing.payment.mock.authorized-accounts", " Tester@X.test , other@x.test "));
        assertThat(c.vnpayInitiationEnabled()).isTrue();
        assertThat(c.snapshotFor("buyer@x.test").methods()).extracting(PaymentCapabilities.Method::code).containsExactly("VNPAY");
        var tester = c.snapshotFor("tester@x.test").methods();
        assertThat(tester).extracting(PaymentCapabilities.Method::code).containsExactly("VNPAY", "MOCK");
        assertThat(tester.get(1).purpose()).isEqualTo(PaymentCapabilities.PURPOSE_TEST);
        assertThat(c.mockInitiationAllowedFor("buyer@x.test")).isFalse();
        assertThat(c.mockInitiationAllowedFor(null)).isFalse();
    }

    @Test
    void mockDisabledMeansNoOneCanInitiateItEvenWhenListedAsAuthorized() {
        var c = of(new MockEnvironment().withProperty("ticketing.payment.mock.enabled", "false")
                .withProperty("ticketing.payment.mock.authorized-accounts", "tester@x.test"));
        assertThat(c.mockInitiationAllowedFor("tester@x.test")).isFalse();
    }

    @Test
    void recoveryAndInitiationAreIndependentAndNeedTheVnpayBeans() {
        var recoveryOnly = of(new MockEnvironment().withProperty("ticketing.payment.vnpay.enabled", "true")
                .withProperty("ticketing.payment.vnpay.recovery-enabled", "true"));
        assertThat(recoveryOnly.vnpayRecoveryEnabled()).isTrue();
        assertThat(recoveryOnly.vnpayInitiationEnabled()).isFalse();
        var withoutBeans = of(new MockEnvironment().withProperty("ticketing.payment.vnpay.initiation-enabled", "true")
                .withProperty("ticketing.payment.vnpay.recovery-enabled", "true"));
        assertThat(withoutBeans.vnpayInitiationEnabled()).isFalse();
        assertThat(withoutBeans.vnpayRecoveryEnabled()).isFalse();
    }

    @Test
    void productionRefusesMockAndForceOutcomeAndAnUnknownEnvironment() {
        assertThatThrownBy(() -> of(new MockEnvironment().withProperty("ticketing.payment.vnpay.environment", "VNPAY_PRODUCTION")))
                .as("mock is enabled by default").isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> of(new MockEnvironment().withProperty("ticketing.payment.vnpay.environment", "VNPAY_PRODUCTION")
                .withProperty("ticketing.payment.mock.enabled", "false").withProperty("ticketing.payment.allow-force-outcome", "true")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> of(new MockEnvironment().withProperty("ticketing.payment.vnpay.environment", "STAGING")))
                .isInstanceOf(IllegalStateException.class);
        var ok = of(new MockEnvironment().withProperty("ticketing.payment.vnpay.environment", "VNPAY_PRODUCTION")
                .withProperty("ticketing.payment.mock.enabled", "false").withProperty("ticketing.payment.vnpay.enabled", "true"));
        assertThat(ok.mockInitiationAllowedFor("a@x.test")).isFalse();
    }

    @Test
    void blankPropertiesFallBackInsteadOfBreakingStartup() {
        var c = of(new MockEnvironment().withProperty("ticketing.payment.mock.enabled", "  ").withProperty("ticketing.payment.vnpay.enabled", ""));
        assertThat(c.mockEnabled()).isTrue();
        assertThat(c.vnpayEnabled()).isFalse();
    }
}
