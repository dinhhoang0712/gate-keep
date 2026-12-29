package com.ticketing.support;

import java.util.List;
import java.util.Set;

/**
 * Pure rule used by {@link TestInfrastructureIsolationGuard}: an automated test must never talk to the shared
 * Development infrastructure (Kafka broker, ticketing/identity PostgreSQL, running services). Endpoints that are
 * Testcontainers-mapped (random high ports) or the inert placeholder {@code localhost:1} are acceptable.
 */
public final class InfrastructureIsolation {

    /** Fixed Development ports from docker-compose / scripts/start-local.ps1. */
    public static final Set<Integer> DEV_PORTS = Set.of(9092, 29092, 5432, 5436, 5437, 8086, 8087, 8091, 9000, 9001);

    private InfrastructureIsolation() { }

    /** @return the first offending endpoint, or null when every endpoint is isolated. */
    public static String firstDevEndpoint(List<String> endpoints) {
        for (String endpoint : endpoints) {
            if (endpoint == null) continue;
            for (String part : endpoint.split(",")) {
                Integer port = portOf(part.trim());
                if (port != null && DEV_PORTS.contains(port)) return part.trim();
            }
        }
        return null;
    }

    static Integer portOf(String endpoint) {
        String e = endpoint;
        int q = e.indexOf('?');
        if (q >= 0) e = e.substring(0, q);
        int slash = e.indexOf('/', e.indexOf("//") >= 0 ? e.indexOf("//") + 2 : 0);
        if (slash >= 0) e = e.substring(0, slash);
        int colon = e.lastIndexOf(':');
        if (colon < 0) return null;
        try {
            return Integer.parseInt(e.substring(colon + 1));
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
