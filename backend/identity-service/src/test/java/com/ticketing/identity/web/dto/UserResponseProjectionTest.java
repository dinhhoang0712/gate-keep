package com.ticketing.identity.web.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ticketing.identity.domain.model.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserResponseProjectionTest {

    private final User user = User.builder()
            .id(UUID.randomUUID()).email("a@b.c").fullName("A").roles(Set.of("USER"))
            .createdAt(Instant.parse("2026-03-12T08:00:00Z")).updatedAt(Instant.parse("2026-04-01T00:00:00Z"))
            .failedLoginAttempts(3).passwordHash("secret-hash").build();

    @Test
    void selfProfileKeepsExactlySixFields() {
        List<String> names = Arrays.stream(UserResponse.class.getRecordComponents()).map(c -> c.getName()).toList();
        assertThat(names).containsExactly("id", "email", "fullName", "roles", "status", "emailVerified");
    }

    @Test
    void adminProjectionAddsOnlyPersistedCreatedAtAsIso8601() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        String json = mapper.writeValueAsString(AdminUserResponse.from(user));
        assertThat(json).contains("\"createdAt\":\"2026-03-12T08:00:00Z\"")
                .doesNotContain("passwordHash", "secret-hash", "failedLoginAttempts", "updatedAt");
        assertThat(mapper.writeValueAsString(UserResponse.from(user))).doesNotContain("createdAt");
    }
}
