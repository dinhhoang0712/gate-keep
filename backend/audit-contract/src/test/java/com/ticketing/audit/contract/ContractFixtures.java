package com.ticketing.audit.contract;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Golden vectors/fixtures live inside this module (hermetic builds, Docker context has no docs/); GoldenSyncTest keeps them identical to docs/qa/centralized-audit. */
final class ContractFixtures {
    static final Path QA = Path.of("src", "test", "resources", "golden");
    static final Path DOCS_QA = Path.of("..", "..", "docs", "qa", "centralized-audit");

    private ContractFixtures() {
    }

    static Path vectors() {
        return must(QA.resolve("canonicalization-vectors.json"));
    }

    static Path schema() {
        return must(QA.resolve("audit-event-schema.json"));
    }

    static List<Path> fixtures(String kind) throws Exception {
        try (Stream<Path> s = Files.list(must(QA.resolve("fixtures").resolve(kind)))) {
            return s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    private static Path must(Path p) {
        if (!Files.exists(p)) {
            throw new AssertionError("Shared QA artifact not found (run from the module directory): " + p.toAbsolutePath().normalize());
        }
        return p;
    }
}
