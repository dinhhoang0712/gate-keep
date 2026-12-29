package com.ticketing.shared.infrastructure.config;

import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.catalog.infrastructure.messaging.PaymentEventListener;
import com.ticketing.catalog.infrastructure.scheduling.ExpireReservationsJob;
import com.ticketing.catalog.infrastructure.scheduling.WaitlistPromotionJob;
import com.ticketing.checkin.infrastructure.messaging.VoidedTicketCacheListener;
import com.ticketing.notification.infrastructure.messaging.TicketEventListener;
import com.ticketing.notification.infrastructure.messaging.UserEventListener;
import com.ticketing.shared.infrastructure.messaging.OutboxRelayPublisher;
import com.ticketing.shared.infrastructure.persistence.SpringDataOutboxEventJpaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** WP-BE-04: consumer group ids are configurable with unchanged defaults; core scheduler jobs have on/off flags (default ON). */
class SchedulerFlagsAndConsumerGroupsTest {

    private static final Map<Class<?>, String> LISTENERS = Map.of(
            PaymentEventListener.class, "ticketing-platform-catalog",
            VoidedTicketCacheListener.class, "ticketing-platform-checkin",
            TicketEventListener.class, "ticketing-platform-notification",
            UserEventListener.class, "ticketing-platform-notification");

    @Test
    void everyListenerResolvesToTheHistoricalGroupIdWithoutAndWithApplicationProperties() throws Exception {
        var props = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        Map<String, Object> loaded = new HashMap<>();
        props.forEach((k, v) -> loaded.put(String.valueOf(k), v));
        var bare = new StandardEnvironment();
        var withProps = new StandardEnvironment();
        withProps.getPropertySources().addFirst(new MapPropertySource("app", loaded));

        int seen = 0;
        for (var entry : LISTENERS.entrySet()) {
            for (Method m : entry.getKey().getDeclaredMethods()) {
                KafkaListener l = m.getAnnotation(KafkaListener.class);
                if (l == null) continue;
                seen++;
                assertThat(bare.resolvePlaceholders(l.groupId())).as(m.getName() + " default").isEqualTo(entry.getValue());
                assertThat(withProps.resolvePlaceholders(l.groupId())).as(m.getName() + " application.properties").isEqualTo(entry.getValue());
            }
        }
        assertThat(seen).isEqualTo(10);
    }

    @Test
    void groupIdCanBeOverriddenPerModule() throws Exception {
        var env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("o", Map.of("kafka.consumer.group.catalog", "iso-catalog")));
        KafkaListener l = PaymentEventListener.class.getDeclaredMethod("onPaymentCompleted", com.ticketing.catalog.infrastructure.messaging.dto.PaymentCompletedEvent.class)
                .getAnnotation(KafkaListener.class);
        assertThat(env.resolvePlaceholders(l.groupId())).isEqualTo("iso-catalog");
    }

    @Test
    void outboxRelayAndWaitlistJobAreOnByDefaultAndOffWhenFlagged() {
        var runner = new ApplicationContextRunner()
                .withBean(SpringDataOutboxEventJpaRepository.class, () -> mock(SpringDataOutboxEventJpaRepository.class))
                .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class))
                .withBean(WaitlistPromotionService.class, () -> mock(WaitlistPromotionService.class))
                .withUserConfiguration(OutboxRelayPublisher.class, WaitlistPromotionJob.class);
        runner.run(ctx -> assertThat(ctx).hasSingleBean(OutboxRelayPublisher.class).hasSingleBean(WaitlistPromotionJob.class));
        runner.withPropertyValues("ticketing.outbox.relay.enabled=true", "ticketing.waitlist.enabled=true")
                .run(ctx -> assertThat(ctx).hasSingleBean(OutboxRelayPublisher.class).hasSingleBean(WaitlistPromotionJob.class));
        runner.withPropertyValues("ticketing.outbox.relay.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(OutboxRelayPublisher.class).hasSingleBean(WaitlistPromotionJob.class));
        runner.withPropertyValues("ticketing.waitlist.enabled=false")
                .run(ctx -> assertThat(ctx).hasSingleBean(OutboxRelayPublisher.class).doesNotHaveBean(WaitlistPromotionJob.class));
    }

    private static ApplicationContextRunner expiryRunner(ReservationExpiryService expiry) {
        return new ApplicationContextRunner()
                .withBean(ReservationExpiryService.class, () -> expiry)
                .withBean(ReservationPaymentGuardPort.class, () -> mock(ReservationPaymentGuardPort.class))
                .withBean(ConfirmReservationUseCase.class, () -> mock(ConfirmReservationUseCase.class))
                .withBean(RefundReservationUseCase.class, () -> mock(RefundReservationUseCase.class))
                .withUserConfiguration(ExpireReservationsJob.class);
    }

    @Test
    void expirySweepRunsByDefaultAndIsSkippedWhenDisabled() {
        var expiry = mock(ReservationExpiryService.class);
        expiryRunner(expiry).run(ctx -> {
            ctx.getBean(ExpireReservationsJob.class).expireStaleReservations();
            verify(expiry).candidates(anyLong(), anyInt());
        });
        var disabledExpiry = mock(ReservationExpiryService.class);
        expiryRunner(disabledExpiry).withPropertyValues("ticketing.reservation.expiry.enabled=false").run(ctx -> {
            ctx.getBean(ExpireReservationsJob.class).expireStaleReservations();
            verify(disabledExpiry, never()).candidates(anyLong(), anyInt());
        });
    }
}
