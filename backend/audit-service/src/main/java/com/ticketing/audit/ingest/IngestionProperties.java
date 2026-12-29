package com.ticketing.audit.ingest;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

/**
 * {@code audit.ingest.*}. {@code topics} maps each source topic to the ONLY sourceService allowed to publish on it (producer identity check):
 * an envelope that claims another source is quarantined as SOURCE_MISMATCH.
 */
@ConfigurationProperties(prefix = "audit.ingest")
public class IngestionProperties {
    private boolean enabled = false;
    private String bootstrapServers = "localhost:9092";
    private String groupId = "audit-service-ingest";
    private Map<String, String> topics = Map.of(
            "audit.events.identity.v1", "identity-service",
            "audit.events.ticketing.v1", "ticketing-platform");
    private String dltTopic = "audit.events.dlt.v1";
    private Duration pollTimeout = Duration.ofMillis(500);
    private Duration initialBackoff = Duration.ofSeconds(1);
    private Duration maxBackoff = Duration.ofSeconds(30);
    private Duration dltSendTimeout = Duration.ofSeconds(10);
    private int maxEnvelopeBytes = 32768;
    private int maxPollRecords = 100;
    /** Optional broker authentication (SASL/SCRAM). Empty = the plain client the isolated tests use. Never logged. */
    private String securityProtocol = "";
    private String saslMechanism = "";
    private String saslJaasConfig = "";
    private Duration lagSampleInterval = Duration.ofSeconds(15);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getBootstrapServers() { return bootstrapServers; }
    public void setBootstrapServers(String v) { this.bootstrapServers = v; }
    public String getGroupId() { return groupId; }
    public void setGroupId(String v) { this.groupId = v; }
    public Map<String, String> getTopics() { return topics; }
    public void setTopics(Map<String, String> v) { this.topics = v; }
    public String getDltTopic() { return dltTopic; }
    public void setDltTopic(String v) { this.dltTopic = v; }
    public Duration getPollTimeout() { return pollTimeout; }
    public void setPollTimeout(Duration v) { this.pollTimeout = v; }
    public Duration getInitialBackoff() { return initialBackoff; }
    public void setInitialBackoff(Duration v) { this.initialBackoff = v; }
    public Duration getMaxBackoff() { return maxBackoff; }
    public void setMaxBackoff(Duration v) { this.maxBackoff = v; }
    public Duration getDltSendTimeout() { return dltSendTimeout; }
    public void setDltSendTimeout(Duration v) { this.dltSendTimeout = v; }
    public int getMaxEnvelopeBytes() { return maxEnvelopeBytes; }
    public void setMaxEnvelopeBytes(int v) { this.maxEnvelopeBytes = v; }
    public String getSecurityProtocol() { return securityProtocol; }
    public void setSecurityProtocol(String v) { this.securityProtocol = v == null ? "" : v; }
    public String getSaslMechanism() { return saslMechanism; }
    public void setSaslMechanism(String v) { this.saslMechanism = v == null ? "" : v; }
    public String getSaslJaasConfig() { return saslJaasConfig; }
    public void setSaslJaasConfig(String v) { this.saslJaasConfig = v == null ? "" : v; }
    public Duration getLagSampleInterval() { return lagSampleInterval; }
    public void setLagSampleInterval(Duration v) { this.lagSampleInterval = v; }

    /** The client settings that authenticate this service to the broker (empty when not configured). */
    public Map<String, Object> securityClientProperties() {
        Map<String, Object> m = new java.util.HashMap<>();
        if (!securityProtocol.isBlank()) {
            m.put("security.protocol", securityProtocol);
        }
        if (!saslMechanism.isBlank()) {
            m.put("sasl.mechanism", saslMechanism);
        }
        if (!saslJaasConfig.isBlank()) {
            m.put("sasl.jaas.config", saslJaasConfig);
        }
        return m;
    }

    public int getMaxPollRecords() { return maxPollRecords; }
    public void setMaxPollRecords(int v) { this.maxPollRecords = v; }
}
