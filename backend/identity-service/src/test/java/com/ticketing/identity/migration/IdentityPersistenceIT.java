package com.ticketing.identity.migration;

import com.ticketing.identity.application.service.AdminUserApplicationService;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.infrastructure.persistence.RefreshTokenRepositoryAdapter;
import com.ticketing.identity.infrastructure.persistence.UserRepositoryAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * F-ID-01 at the application level: Hibernate validates every mapped column against the Flyway-built schema (it would have failed on the
 * missing users.password_throttle_until), and the real AdminUserApplicationService writes admin_user_audit through the real adapters.
 */
@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.datasource.password=unused", "spring.flyway.enabled=true"})
@Import({UserRepositoryAdapter.class, RefreshTokenRepositoryAdapter.class, AdminUserApplicationService.class})
class IdentityPersistenceIT {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @Autowired AdminUserApplicationService admin;
    @Autowired UserRepositoryAdapter users;
    @Autowired JdbcTemplate jdbc;

    @Test
    void adminSearchFiltersByTextRoleAndStatusWithLiteralWildcards() {
        String tag = "srch" + UUID.randomUUID().toString().substring(0, 8);
        for (var e : new Object[][] {{tag + "-a@example.com", "Alice Nguyen", Set.of("USER"), UserStatus.ACTIVE},
                {tag + "-b@example.com", "Bob " + tag.toUpperCase(), Set.of("USER", "ORGANIZER"), UserStatus.LOCKED},
                {tag + "-c@example.com", "Carol 100%", Set.of("ADMIN"), UserStatus.ACTIVE}}) {
            @SuppressWarnings("unchecked") Set<String> roles = (Set<String>) e[2];
            users.save(User.builder().id(UUID.randomUUID()).email((String) e[0]).passwordHash("h").fullName((String) e[1]).roles(roles)
                    .status((UserStatus) e[3]).createdAt(Instant.now()).updatedAt(Instant.now()).build());
        }
        var page = org.springframework.data.domain.PageRequest.of(0, 20, org.springframework.data.domain.Sort.by("email").ascending());
        assertThat(users.search(tag.toUpperCase(), null, null, page).getTotalElements()).isEqualTo(3); // case-insensitive, email or name
        assertThat(users.search(tag, "ORGANIZER", null, page).getContent()).extracting(User::getEmail).containsExactly(tag + "-b@example.com");
        assertThat(users.search(tag, null, UserStatus.ACTIVE, page).getTotalElements()).isEqualTo(2);
        assertThat(users.search(tag, "USER", UserStatus.LOCKED, page).getTotalElements()).isEqualTo(1);
        assertThat(users.search("100%", null, null, page).getTotalElements()).isEqualTo(1); // % is literal
        assertThat(users.search(tag + "%", null, null, page).getTotalElements()).isZero();
        assertThat(users.search(tag, null, null, org.springframework.data.domain.PageRequest.of(1, 2, page.getSort())).getContent()).hasSize(1);
    }

    @Test
    void adminStatusAndRoleChangesWriteTheirAuditRowsAndThrottleColumnRoundTrips() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("root@example.com", "n/a"));
        try {
            UUID root = UUID.randomUUID();
            UUID target = UUID.randomUUID();
            for (var e : new Object[][] {{root, "root@example.com", Set.of("ADMIN")}, {target, "target@example.com", Set.of("USER")}}) {
                @SuppressWarnings("unchecked") Set<String> roles = (Set<String>) e[2];
                users.save(User.builder().id((UUID) e[0]).email((String) e[1]).passwordHash("h").fullName("N").roles(roles).status(UserStatus.ACTIVE)
                        .passwordThrottleUntil(Instant.parse("2030-01-01T00:00:00Z")).createdAt(Instant.now()).updatedAt(Instant.now()).build());
            }
            admin.updateStatus(target, UserStatus.LOCKED);
            admin.updateRoles(target, Set.of("USER", "ORGANIZER"));
            assertThat(jdbc.queryForList("SELECT action FROM admin_user_audit WHERE target_user_id = ? ORDER BY id", String.class, target)).containsExactly("STATUS", "ROLES");
            assertThat(jdbc.queryForObject("SELECT actor_email FROM admin_user_audit WHERE target_user_id = ? AND action = 'STATUS'", String.class, target)).isEqualTo("root@example.com");
            assertThat(users.findById(target).orElseThrow().getPasswordThrottleUntil()).isEqualTo(Instant.parse("2030-01-01T00:00:00Z"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
