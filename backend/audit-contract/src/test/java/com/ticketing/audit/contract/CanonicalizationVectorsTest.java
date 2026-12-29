package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** E-09 as an automated test: every one of the 34 shared vectors must agree with the Python/Node reference (WP12-03). */
class CanonicalizationVectorsTest {
    private static JsonNode vectors() throws Exception {
        return new ObjectMapper().readTree(Files.readString(ContractFixtures.vectors()));
    }

    @Test
    void thereAreExactly34Vectors() throws Exception {
        assertThat(vectors().get("vectors")).hasSize(34);
    }

    @TestFactory
    List<DynamicTest> everyVectorAgreesWithTheReference() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode v : vectors().get("vectors")) {
            tests.add(DynamicTest.dynamicTest(v.get("id").asText() + " " + v.get("kind").asText() + " " + v.get("note").asText(), () -> run(v)));
        }
        return tests;
    }

    private static void run(JsonNode v) {
        String kind = v.get("kind").asText();
        String input = v.get("input").asText();
        boolean accept = v.get("expect").asText().equals("ACCEPT");
        try {
            switch (kind) {
                case "canon" -> {
                    String canonical = CanonicalJson.canonicalize(StrictJsonParser.parse(input));
                    assertThat(accept).as("expected REJECT but accepted").isTrue();
                    assertThat(CanonicalJson.sha256Hex(canonical)).isEqualTo(v.get("sha256").asText());
                    if (v.has("canonical")) {
                        assertThat(canonical).isEqualTo(v.get("canonical").asText());
                    }
                }
                case "envelope" -> {
                    String fp = EnvelopeVerifier.fingerprintOf(input);
                    assertThat(accept).as("expected REJECT but accepted").isTrue();
                    assertThat(fp).isEqualTo(v.get("sha256").asText());
                }
                case "timestamp" -> {
                    String n = CanonicalTimestamp.normalize(input);
                    assertThat(accept).as("expected REJECT but accepted").isTrue();
                    assertThat(n).isEqualTo(v.get("normalized").asText());
                }
                default -> throw new AssertionError("unknown vector kind " + kind);
            }
        } catch (ContractException e) {
            assertThat(accept).as("unexpected rejection " + e.code()).isFalse();
            assertThat(e.code()).isEqualTo(v.get("reason").asText());
        }
    }
}
