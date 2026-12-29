package com.ticketing.audit.contract;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PartitionKeysTest {
    private static final String EVENT = UUID.randomUUID().toString();

    @Test
    void uuidResourceIdsAreUnchangedAndKeyedByType() {
        String id = UUID.randomUUID().toString();
        assertThat(PartitionKeys.of("USER", id, EVENT)).isEqualTo("USER|" + id);
        assertThat(PartitionKeys.of("RESERVATION", id, EVENT)).isNotEqualTo(PartitionKeys.of("TICKET", id, EVENT));
    }

    @Test
    void fallsBackToTheEventIdWhenThereIsNoUsableResource() {
        assertThat(PartitionKeys.of("USER", null, EVENT)).isEqualTo(EVENT);
        assertThat(PartitionKeys.of("USER", "  ", EVENT)).isEqualTo(EVENT);
        assertThat(PartitionKeys.of(null, "x", EVENT)).isEqualTo(EVENT);
        assertThat(PartitionKeys.of("user", "x", EVENT)).as("type must be an enumerated upper-case constant").isEqualTo(EVENT);
        assertThat(PartitionKeys.of("USER", "x".repeat(200), EVENT)).as("over-long ids fall back").isEqualTo(EVENT);
    }

    @Test
    void theSeparatorAndOtherUnsafeCharactersCannotCreateCollisions() {
        assertThat(PartitionKeys.of("A", "b|C", EVENT)).isEqualTo("A|b%7CC");
        assertThat(PartitionKeys.of("A", "b%7CC", EVENT)).isEqualTo("A|b%257CC");
        assertThat(PartitionKeys.of("A", "b|C", EVENT)).isNotEqualTo(PartitionKeys.of("A", "b%7CC", EVENT));
        assertThat(PartitionKeys.of("A", "é\n ", EVENT)).isEqualTo("A|%C3%A9%0A%20");
    }

    @Test
    void derivesTheKeyFromAnEnvelope() {
        String id = UUID.randomUUID().toString();
        String env = "{\"eventId\":\"" + EVENT + "\",\"resource\":{\"type\":\"USER\",\"id\":\"" + id + "\"}}";
        assertThat(PartitionKeys.ofEnvelope(env)).isEqualTo("USER|" + id);
        assertThat(PartitionKeys.ofEnvelope("{\"eventId\":\"" + EVENT + "\",\"resource\":{\"type\":\"USER\",\"id\":null}}")).isEqualTo(EVENT);
    }
}
