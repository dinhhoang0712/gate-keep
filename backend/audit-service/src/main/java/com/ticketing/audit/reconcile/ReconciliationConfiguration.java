package com.ticketing.audit.reconcile;

import com.ticketing.audit.ingest.IngestionProcessor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

/** WP12-07 wiring. OFF by default ({@code audit.reconcile.enabled=false}): an instance without reachable sources still starts. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(ReconciliationProperties.class)
public class ReconciliationConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock reconciliationClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnProperty(name = "audit.reconcile.enabled", havingValue = "true")
    SourceClients reconciliationSourceClients(ReconciliationProperties props) {
        Map<String, SourceClient> clients = new LinkedHashMap<>();
        props.getSources().forEach((name, s) -> {
            if (s.getBaseUrl() == null || s.getCredential() == null || s.getCredential().length() < 32) {
                throw new IllegalStateException("audit.reconcile.sources." + name + " needs base-url and a credential of at least 32 characters");
            }
            clients.put(name, new HttpSourceClient(s.getBaseUrl(), s.getCredential(), props.getConnectTimeout(), props.getRequestTimeout()));
        });
        return new SourceClients(clients);
    }

    @Bean
    @ConditionalOnProperty(name = "audit.reconcile.enabled", havingValue = "true")
    Reconciler reconciler(SourceClients reconciliationSourceClients, ReconciliationRepository repo, ReconciliationProperties props,
                          MeterRegistry meters, Clock clock, com.ticketing.audit.persistence.LeaseRepository leases) {
        return new Reconciler(reconciliationSourceClients.byService(), repo, props, meters, clock, leases);
    }

    @Bean
    @ConditionalOnProperty(name = "audit.reconcile.enabled", havingValue = "true")
    ReplayService replayService(SourceClients reconciliationSourceClients, ReconciliationRepository repo, IngestionProcessor processor,
                                ReconciliationProperties props, MeterRegistry meters, Clock clock, com.ticketing.audit.persistence.LeaseRepository leases) {
        return new ReplayService(reconciliationSourceClients.byService(), repo, processor, props, meters, clock, leases);
    }

    @Bean
    @ConditionalOnProperty(name = "audit.reconcile.enabled", havingValue = "true")
    ReconciliationScheduler reconciliationScheduler(Reconciler reconciler, ReplayService replay, ReconciliationProperties props) {
        return new ReconciliationScheduler(reconciler, replay, props);
    }

    static class ReconciliationScheduler {
        private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReconciliationScheduler.class);
        private final Reconciler reconciler;
        private final ReplayService replay;
        private final ReconciliationProperties props;

        ReconciliationScheduler(Reconciler reconciler, ReplayService replay, ReconciliationProperties props) {
            this.reconciler = reconciler;
            this.replay = replay;
            this.props = props;
        }

        @Scheduled(initialDelayString = "${audit.reconcile.interval:PT5M}", fixedDelayString = "${audit.reconcile.interval:PT5M}")
        void tick() {
            for (String source : reconciler.sources()) {
                try {
                    Reconciler.RunResult r = reconciler.reconcile(source);
                    if (props.isAutoReplay() && "COMPLETED".equals(r.status())) {
                        replay.replayMissing(source);
                    }
                } catch (RuntimeException e) {
                    log.error("Scheduled reconciliation of {} failed: {}", source, e.getClass().getSimpleName());
                }
            }
        }
    }
}
