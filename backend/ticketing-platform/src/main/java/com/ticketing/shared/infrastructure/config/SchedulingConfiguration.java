package com.ticketing.shared.infrastructure.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Outbox relay, reservation expiry, waitlist, payment reconciliation and the audit relay are all @Scheduled.
 * It is NOT active while the one-shot historical import runs ({@code audit.backfill.mode} set): the importer must not start outbox/audit relays,
 * expiry, waitlist or payment-reconciliation jobs. Deterministic: no scheduled method is ever registered, independent of timing or database permissions.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("T(org.springframework.util.StringUtils).isEmpty('${audit.backfill.mode:}')")
@EnableScheduling
public class SchedulingConfiguration {
}
