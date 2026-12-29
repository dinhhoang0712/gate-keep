package com.ticketing.audit.contract;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The approved audit event catalog as data (classpath {@code /contract/audit-event-catalog.csv}). Used by the source recorders and the central ingest
 * to reject an event whose action is unknown, whose outcome the catalog does not allow for that action, or whose source service does not own the action.
 */
public final class AuditCatalog {
    public record Entry(String id, String sourceService, String domain, String action, String resourceType, Set<String> outcomes, boolean mandatory) {
    }

    private static final AuditCatalog DEFAULT = load("/contract/audit-event-catalog.csv");

    private final Map<String, Entry> byAction;

    private AuditCatalog(Map<String, Entry> byAction) {
        this.byAction = byAction;
    }

    public static AuditCatalog defaultCatalog() {
        return DEFAULT;
    }

    static AuditCatalog load(String resource) {
        try (var in = AuditCatalog.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing classpath resource " + resource);
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) {
                    if (!l.isBlank()) {
                        lines.add(l);
                    }
                }
            }
            List<String> header = List.of(lines.get(0).split(","));
            int id = header.indexOf("id"), svc = header.indexOf("source_service"), dom = header.indexOf("domain"), act = header.indexOf("action"),
                    res = header.indexOf("resource_type"), out = header.indexOf("outcomes"), cls = header.indexOf("class");
            Map<String, Entry> map = new LinkedHashMap<>();
            for (String line : lines.subList(1, lines.size())) {
                String[] c = line.split(",", -1);
                map.put(c[act], new Entry(c[id], c[svc], c[dom], c[act], c[res], new TreeSet<>(List.of(c[out].split("\\|"))), "MANDATORY".equals(c[cls])));
            }
            return new AuditCatalog(Collections.unmodifiableMap(map));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the audit event catalog", e);
        }
    }

    public Entry entry(String action) {
        return byAction.get(action);
    }

    public Set<String> actions() {
        return byAction.keySet();
    }

    public Map<String, Entry> all() {
        return byAction;
    }

    /** @return null when the event is consistent with the catalog, otherwise a stable error code */
    public String violation(String action, String outcome, String sourceServiceHeader) {
        Entry e = byAction.get(action);
        if (e == null) {
            return "ACTION_NOT_IN_CATALOG";
        }
        if (!e.outcomes().contains(outcome)) {
            return "OUTCOME_NOT_ALLOWED_FOR_ACTION";
        }
        if (sourceServiceHeader != null) {
            String owner = switch (e.sourceService()) {
                case "identity" -> "identity-service";
                case "ticketing" -> "ticketing-platform";
                case "audit" -> "audit-service";
                default -> e.sourceService();
            };
            if (!owner.equals(sourceServiceHeader)) {
                return "SOURCE_SERVICE_MISMATCH";
            }
        }
        return null;
    }
}
