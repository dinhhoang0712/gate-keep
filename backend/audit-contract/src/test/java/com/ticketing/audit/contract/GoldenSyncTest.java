package com.ticketing.audit.contract;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The module's golden copies must equal the project's QA artifacts (when the docs tree is present, i.e. a full checkout) and the packaged schema. */
class GoldenSyncTest {
    @Test
    void goldenCopiesAreIdenticalToTheQaArtifactsWhenTheyAreAvailable() throws Exception {
        if (!Files.isDirectory(ContractFixtures.DOCS_QA)) {
            return; // Docker build context: only this module is present
        }
        for (String name : List.of("canonicalization-vectors.json", "audit-event-catalog.csv", "audit-event-schema.json")) {
            assertThat(Files.readAllBytes(ContractFixtures.QA.resolve(name))).as(name).isEqualTo(Files.readAllBytes(ContractFixtures.DOCS_QA.resolve(name)));
        }
        try (Stream<Path> s = Files.walk(ContractFixtures.QA.resolve("fixtures"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                Path rel = ContractFixtures.QA.resolve("fixtures").relativize(p);
                assertThat(Files.readAllBytes(p)).as(rel.toString()).isEqualTo(Files.readAllBytes(ContractFixtures.DOCS_QA.resolve("fixtures").resolve(rel)));
            }
        }
    }

    @Test
    void packagedSchemaEqualsTheGoldenSchema() throws Exception {
        try (var in = EnvelopeVerifier.class.getResourceAsStream("/contract/audit-event-schema.json")) {
            assertThat(in.readAllBytes()).isEqualTo(Files.readAllBytes(ContractFixtures.QA.resolve("audit-event-schema.json")));
        }
    }
}
