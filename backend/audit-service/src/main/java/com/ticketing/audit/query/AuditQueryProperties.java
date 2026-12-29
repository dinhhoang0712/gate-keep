package com.ticketing.audit.query;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code audit.query.*}. The export row cap and timeouts are PLACEHOLDERS (doc 17): their final values need a workload justification
 * (BATCH-14); until then they err on the small side and an over-cap export is refused, never silently truncated.
 */
@ConfigurationProperties(prefix = "audit.query")
public class AuditQueryProperties {
    private int defaultLimit = 50;
    private int maxLimit = 200;
    private int searchTimeoutSeconds = 5;
    private int exportTimeoutSeconds = 30;
    private int exportMaxRows = 10_000;
    private int maxUnanchoredSpanDays = 31;
    private int maxReplayIds = 1000;

    public int getDefaultLimit() { return defaultLimit; }
    public void setDefaultLimit(int v) { this.defaultLimit = v; }
    public int getMaxLimit() { return maxLimit; }
    public void setMaxLimit(int v) { this.maxLimit = v; }
    public int getSearchTimeoutSeconds() { return searchTimeoutSeconds; }
    public void setSearchTimeoutSeconds(int v) { this.searchTimeoutSeconds = v; }
    public int getExportTimeoutSeconds() { return exportTimeoutSeconds; }
    public void setExportTimeoutSeconds(int v) { this.exportTimeoutSeconds = v; }
    public int getExportMaxRows() { return exportMaxRows; }
    public void setExportMaxRows(int v) { this.exportMaxRows = v; }
    public int getMaxUnanchoredSpanDays() { return maxUnanchoredSpanDays; }
    public void setMaxUnanchoredSpanDays(int v) { this.maxUnanchoredSpanDays = v; }
    public int getMaxReplayIds() { return maxReplayIds; }
    public void setMaxReplayIds(int v) { this.maxReplayIds = v; }
}
