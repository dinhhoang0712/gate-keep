package com.ticketing.shared.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
class SchedulingConfig {

    @Bean
    ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.build();
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(com.ticketing.payment.application.service.PaymentCapabilities.VNPAY_ENABLED_EXPRESSION)
    ThreadPoolTaskScheduler vnpayReconciliationScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.poolSize(1).threadNamePrefix("vnpay-reconciliation-").build();
    }

    @Bean
    ThreadPoolTaskScheduler catalogRecoveryScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.poolSize(1).threadNamePrefix("catalog-recovery-").build();
    }
}
