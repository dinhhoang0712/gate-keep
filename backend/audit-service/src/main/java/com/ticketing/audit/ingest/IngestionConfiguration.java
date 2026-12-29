package com.ticketing.audit.ingest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the ingestion consumer. Off by default ({@code audit.ingest.enabled=false}) so an instance without a broker still starts. */
@Configuration
@EnableConfigurationProperties(IngestionProperties.class)
public class IngestionConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "audit.ingest.enabled", havingValue = "true")
    KafkaDeadLetterPublisher deadLetterPublisher(IngestionProperties props) {
        return new KafkaDeadLetterPublisher(props);
    }

    /** With ingestion disabled nothing is consumed, so nothing can be quarantined; the guard makes any accidental use loud. */
    @Bean
    @ConditionalOnProperty(name = "audit.ingest.enabled", havingValue = "false", matchIfMissing = true)
    DeadLetterPublisher disabledDeadLetterPublisher() {
        return (t, p, o, k, v, kind, reason) -> {
            throw new IllegalStateException("audit ingestion is disabled");
        };
    }

    @Bean
    @ConditionalOnProperty(name = "audit.ingest.enabled", havingValue = "true")
    SmartLifecycle ingestionLifecycle(IngestionProperties props, IngestionProcessor processor, io.micrometer.core.instrument.MeterRegistry meters) {
        IngestionConsumer consumer = new IngestionConsumer(props, processor, meters);
        return new SmartLifecycle() {
            private volatile boolean running;

            @Override
            public void start() {
                consumer.start();
                running = true;
            }

            @Override
            public void stop() {
                consumer.close();
                running = false;
            }

            @Override
            public boolean isRunning() {
                return running;
            }
        };
    }
}
