package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** The allowlist must cover every action of the audit event catalog (and nothing the catalog does not know), and never allow a secret-like key. */
class AllowlistCoverageTest {
    private static final Pattern SECRETISH = Pattern.compile("(?i)(password|passwd|secret|token|credential|api[_-]?key|authorization|qr|cookie|otp|private)");

    private static Set<String> catalogActions() throws Exception {
        List<String> lines = Files.readAllLines(ContractFixtures.QA.resolve("audit-event-catalog.csv"));
        String[] header = lines.get(0).split(",");
        int col = List.of(header).indexOf("action");
        Set<String> actions = new HashSet<>();
        for (String line : lines.subList(1, lines.size())) {
            if (!line.isBlank()) {
                actions.add(line.split(",")[col]);
            }
        }
        return actions;
    }

    private static JsonNode allowlist() throws Exception {
        try (var in = AllowlistCoverageTest.class.getResourceAsStream("/contract/payload-allowlist.json")) {
            return new ObjectMapper().readTree(in).get("actions");
        }
    }

    @Test
    void everyCatalogActionHasAnAllowlistEntryAndNoUnknownActionIsAllowlisted() throws Exception {
        Set<String> catalog = catalogActions();
        Set<String> listed = new HashSet<>();
        allowlist().fieldNames().forEachRemaining(listed::add);
        assertThat(catalog).hasSize(59);
        assertThat(listed).containsExactlyInAnyOrderElementsOf(catalog);
    }

    @Test
    void everyEntryDeclaresAllThreePartsAndNoKeyLooksLikeASecret() throws Exception {
        allowlist().fields().forEachRemaining(e -> {
            for (String part : List.of("before", "after", "metadata")) {
                assertThat(e.getValue().has(part)).as(e.getKey() + "." + part).isTrue();
                e.getValue().get(part).forEach(k -> assertThat(SECRETISH.matcher(k.asText()).find()).as(e.getKey() + " key " + k).isFalse());
            }
        });
    }
}
