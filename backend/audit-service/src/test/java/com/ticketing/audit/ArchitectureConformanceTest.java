package com.ticketing.audit;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BATCH-12B targeted architecture conformance (source-level, no new dependency). Rules of the final system boundaries:
 * <ol>
 *   <li>audit-contract is a pure library: no Spring, JDBC or Kafka.</li>
 *   <li>audit-service never depends on identity-service or ticketing-platform code, and neither depends on audit-service code; the only
 *       shared code is {@code com.ticketing.audit.contract}.</li>
 *   <li>Business modules of ticketing-platform reach the audit ledger only through the AuditPort / AuditFact / AuditActor / AuditIds /
 *       AuditRefusals abstractions, never through {@code shared.infrastructure.audit}.</li>
 *   <li>Only audit-service touches the central tables (audit_events, audit_ingestion_failures, audit_reconciliation_*, audit_leases).</li>
 *   <li>audit-service packages form an acyclic graph.</li>
 * </ol>
 * The test reads the sibling modules' sources through the reactor layout (../module); it is skipped, not passed, when run outside it.
 */
class ArchitectureConformanceTest {
    private static final Path BACKEND = Path.of("").toAbsolutePath().getParent();
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.]+);", Pattern.MULTILINE);

    private static List<Path> javaFiles(String module) throws IOException {
        Path root = BACKEND.resolve(module).resolve("src/main/java");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(root), "sibling module not present: " + module);
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    private static List<String> importsOf(Path file) throws IOException {
        List<String> out = new ArrayList<>();
        Matcher m = IMPORT.matcher(Files.readString(file));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    private static List<String> violations(String module, Pattern forbiddenImport, Pattern onlyInPath) throws IOException {
        List<String> bad = new ArrayList<>();
        for (Path f : javaFiles(module)) {
            String rel = f.toString().replace('\\', '/');
            if (onlyInPath != null && !onlyInPath.matcher(rel).find()) {
                continue;
            }
            for (String imp : importsOf(f)) {
                if (forbiddenImport.matcher(imp).find()) {
                    bad.add(module + ": " + f.getFileName() + " imports " + imp);
                }
            }
        }
        return bad;
    }

    @Test
    void auditContractIsAPureLibrary() throws IOException {
        assertThat(violations("audit-contract", Pattern.compile("^(org\\.springframework|java\\.sql|javax\\.sql|org\\.apache\\.kafka|jakarta\\.)"), null)).isEmpty();
        String pom = Files.readString(BACKEND.resolve("audit-contract/pom.xml")).replaceAll("(?s)<parent>.*?</parent>", ""); // the Boot parent only manages versions
        assertThat(pom).doesNotContain("spring-boot-starter-").doesNotContain("spring-kafka").doesNotContain("postgresql");
    }

    @Test
    void theThreeServicesShareOnlyTheContractPackage() throws IOException {
        Pattern businessOfOthers = Pattern.compile("^com\\.ticketing\\.(identity|catalog|payment|checkin|notification|reporting|shared)\\.");
        assertThat(violations("audit-service", businessOfOthers, null)).isEmpty();
        Pattern auditServiceCode = Pattern.compile("^com\\.ticketing\\.audit\\.(?!contract\\.)");
        assertThat(violations("identity-service", auditServiceCode, null)).isEmpty();
        assertThat(violations("ticketing-platform", auditServiceCode, null)).isEmpty();
        for (String pom : new String[]{"identity-service", "ticketing-platform"}) {
            assertThat(Files.readString(BACKEND.resolve(pom + "/pom.xml"))).as(pom + " must not depend on audit-service").doesNotContain("<artifactId>audit-service</artifactId>");
        }
        assertThat(Files.readString(BACKEND.resolve("audit-service/pom.xml"))).doesNotContain("<artifactId>identity-service</artifactId>")
                .doesNotContain("<artifactId>ticketing-platform</artifactId>");
    }

    @Test
    void ticketingBusinessModulesUseOnlyTheAuditAbstractions() throws IOException {
        Pattern infra = Pattern.compile("^com\\.ticketing\\.shared\\.infrastructure\\.audit");
        Pattern modules = Pattern.compile("/com/ticketing/(catalog|payment|checkin|notification|reporting)/");
        assertThat(violations("ticketing-platform", infra, modules)).isEmpty();
    }

    @Test
    void centralAuditTablesAreTouchedByAuditServiceOnly() throws IOException {
        Pattern tables = Pattern.compile("audit_events|audit_ingestion_failures|audit_reconciliation_|audit_leases|audit_discrepancy_reviews");
        for (String module : new String[]{"identity-service", "ticketing-platform"}) {
            for (Path f : javaFiles(module)) {
                assertThat(tables.matcher(Files.readString(f)).find()).as(module + "/" + f.getFileName() + " must not reference central audit tables").isFalse();
            }
        }
    }

    @Test
    void auditServicePackagesAreAcyclic() throws IOException {
        Map<String, Set<String>> deps = new TreeMap<>();
        Pattern own = Pattern.compile("^com\\.ticketing\\.audit\\.(\\w+)\\.");
        for (Path f : javaFiles("audit-service")) {
            String rel = f.toString().replace('\\', '/');
            Matcher pm = Pattern.compile("/com/ticketing/audit/(\\w+)/[^/]+\\.java$").matcher(rel);
            if (!pm.find()) {
                continue;
            }
            String pkg = pm.group(1);
            deps.computeIfAbsent(pkg, k -> new TreeSet<>());
            for (String imp : importsOf(f)) {
                Matcher m = own.matcher(imp);
                if (m.find() && !m.group(1).equals(pkg) && !m.group(1).equals("contract")) {
                    deps.get(pkg).add(m.group(1));
                }
            }
        }
        List<String> cycles = new ArrayList<>();
        for (String a : deps.keySet()) {
            for (String b : deps.get(a)) {
                if (reaches(deps, b, a, new TreeSet<>())) {
                    cycles.add(a + " <-> " + b);
                }
            }
        }
        assertThat(cycles).as("package dependency cycles in audit-service: " + deps).isEmpty();
    }

    private static boolean reaches(Map<String, Set<String>> deps, String from, String target, Set<String> seen) {
        if (!seen.add(from)) {
            return false;
        }
        for (String next : deps.getOrDefault(from, Set.of())) {
            if (next.equals(target) || reaches(deps, next, target, seen)) {
                return true;
            }
        }
        return false;
    }
}
