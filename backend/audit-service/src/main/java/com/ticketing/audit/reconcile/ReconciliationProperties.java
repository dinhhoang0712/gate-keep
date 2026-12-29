package com.ticketing.audit.reconcile;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code audit.reconcile.*}. {@code sources} maps a sourceService name to its internal base URL and its dedicated, read-only reconciliation
 * credential (D-A06: one credential per source, never shared with user tokens or with the authority-check secret).
 */
@ConfigurationProperties(prefix = "audit.reconcile")
public class ReconciliationProperties {
    public static class Source {
        private String baseUrl;
        private String credential;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String v) { this.baseUrl = v; }
        public String getCredential() { return credential; }
        public void setCredential(String v) { this.credential = v; }
    }

    private boolean enabled = false;
    private boolean autoReplay = false;
    private Map<String, Source> sources = new LinkedHashMap<>();
    private int pageSize = 1000;
    /** How long a published event may be absent centrally before it is a MISSING_IN_CENTRAL discrepancy rather than normal ingest lag. */
    private Duration ingestSla = Duration.ofMinutes(10);
    private Duration interval = Duration.ofMinutes(5);
    private Duration connectTimeout = Duration.ofSeconds(3);
    private Duration requestTimeout = Duration.ofSeconds(10);
    /** A RUNNING run older than this belongs to a process that died; it is closed as FAILED by the next run of that source. */
    private Duration staleRunAfter = Duration.ofMinutes(30);
    private Duration leaseTtl = Duration.ofSeconds(60);
    private int maxReplayPerRun = 500;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public boolean isAutoReplay() { return autoReplay; }
    public void setAutoReplay(boolean v) { this.autoReplay = v; }
    public Map<String, Source> getSources() { return sources; }
    public void setSources(Map<String, Source> v) { this.sources = v; }
    public int getPageSize() { return pageSize; }
    public void setPageSize(int v) { this.pageSize = Math.max(1, Math.min(v, 1000)); }
    public Duration getIngestSla() { return ingestSla; }
    public void setIngestSla(Duration v) { this.ingestSla = v; }
    public Duration getLeaseTtl() { return leaseTtl; }
    public void setLeaseTtl(Duration v) { this.leaseTtl = v; }
    public Duration getInterval() { return interval; }
    public void setInterval(Duration v) { this.interval = v; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration v) { this.connectTimeout = v; }
    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration v) { this.requestTimeout = v; }
    public Duration getStaleRunAfter() { return staleRunAfter; }
    public void setStaleRunAfter(Duration v) { this.staleRunAfter = v; }
    public int getMaxReplayPerRun() { return maxReplayPerRun; }
    public void setMaxReplayPerRun(int v) { this.maxReplayPerRun = Math.max(1, v); }
}
