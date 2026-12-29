package com.ticketing.audit.reconcile;

import java.util.Map;

/** The reconciliation source clients keyed by sourceService (a dedicated type so it is never confused with Spring's collection injection of SourceClient beans). */
public record SourceClients(Map<String, SourceClient> byService) {
}
