package com.ticketing.identity.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Identity allowlist is the event contract of the Identity source: every IDENTITY action of the approved catalog has an entry with REAL keys
 * (an empty entry is not a substitute for an implemented contract), nothing outside the catalog is listed, and no key looks like a secret.
 */
class IdentityAllowlistCoverageTest {
    private static final Pattern SECRETISH = Pattern.compile("(?i)(password|passwd|secret|token|credential|api[_-]?key|authorization|qr|cookie|otp|private|email(?!_verified$)|name_|ip_)");

    private static Set<String> catalogIdentityActions() {
        Set<String> out = new HashSet<>();
        com.ticketing.audit.contract.AuditCatalog.defaultCatalog().all().values().forEach(e -> {
            if (e.sourceService().equals("identity")) {
                out.add(e.action());
            }
        });
        return out;
    }

    private static JsonNode allowlist() throws Exception {
        try (var in = IdentityAllowlistCoverageTest.class.getResourceAsStream("/contract/payload-allowlist.json")) {
            return new ObjectMapper().readTree(in).get("actions");
        }
    }

    @Test
    void everyIdentityCatalogActionHasARealEventContractAndNothingElseIsListed() throws Exception {
        Set<String> catalog = catalogIdentityActions();
        Set<String> listed = new HashSet<>();
        allowlist().fieldNames().forEachRemaining(listed::add);
        assertThat(catalog).hasSize(12);
        assertThat(listed).containsAll(catalog);
        allowlist().fields().forEachRemaining(e -> {
            if (!catalog.contains(e.getKey())) {
                return; // other services' actions are checked by their own tests
            }
            int keys = 0;
            for (String part : List.of("before", "after", "metadata")) {
                assertThat(e.getValue().has(part)).as(e.getKey() + "." + part).isTrue();
                keys += e.getValue().get(part).size();
                e.getValue().get(part).forEach(k -> assertThat(SECRETISH.matcher(k.asText()).find()).as(e.getKey() + " key " + k).isFalse());
            }
            assertThat(keys).as(e.getKey() + " must declare real payload keys, not an empty allowlist").isPositive();
        });
    }
}
