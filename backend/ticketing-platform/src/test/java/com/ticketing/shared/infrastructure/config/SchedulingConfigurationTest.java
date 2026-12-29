package com.ticketing.shared.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;

/** The one-shot historical import must not start any scheduled job (outbox/audit relay, expiry, payment reconciliation): deterministic, not timing based. */
class SchedulingConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(SchedulingConfiguration.class);

    @Test
    void schedulingIsRegisteredInNormalOperation() {
        runner.run(ctx -> assertThat(ctx).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class));
    }

    @Test
    void schedulingIsNotRegisteredWhileTheHistoricalImportRuns() {
        for (String mode : new String[]{"dry-run", "execute", "verify"}) {
            runner.withPropertyValues("audit.backfill.mode=" + mode).run(ctx -> assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class));
        }
    }

    @Test
    void theBackfillProfileSwitchesOffWebKafkaConsumersRelayAndMigrations() throws Exception {
        var p = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-backfill.properties"));
        assertThat(p.getProperty("spring.main.web-application-type")).isEqualTo("none");
        assertThat(p.getProperty("spring.kafka.listener.auto-startup")).isEqualTo("false");
        assertThat(p.getProperty("audit.relay.enabled")).isEqualTo("false");
        assertThat(p.getProperty("spring.flyway.enabled")).isEqualTo("false");
    }
}
