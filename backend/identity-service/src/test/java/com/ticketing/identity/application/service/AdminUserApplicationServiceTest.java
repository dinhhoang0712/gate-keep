package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.RefreshTokenRepositoryPort;
import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.exception.ConflictException;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserApplicationServiceTest {
    @Mock
    private UserRepositoryPort userRepositoryPort;
    @Mock
    private RefreshTokenRepositoryPort refreshTokenRepositoryPort;
    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    void lastActiveAdminCannotBeLockedOrLoseAdminRole() {
        AdminUserApplicationService service =
                new AdminUserApplicationService(userRepositoryPort, refreshTokenRepositoryPort);
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);

        UUID id = UUID.randomUUID();
        User admin = User.builder()
                .id(id).email("admin@example.com").passwordHash("hash").fullName("Admin")
                .roles(Set.of("ADMIN")).status(UserStatus.ACTIVE).failedLoginAttempts(0)
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        when(userRepositoryPort.findById(id)).thenReturn(Optional.of(admin));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);

        assertThatThrownBy(() -> service.updateStatus(id, UserStatus.LOCKED))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.updateRoles(id, Set.of("USER")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void getByIdUsesNonLockingReadPath() {
        AdminUserApplicationService service =
                new AdminUserApplicationService(userRepositoryPort, refreshTokenRepositoryPort);
        UUID id = UUID.randomUUID();
        User user = User.builder()
                .id(id).email("u@example.com").passwordHash("hash").fullName("U")
                .roles(Set.of("USER")).status(UserStatus.ACTIVE).failedLoginAttempts(0)
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        when(userRepositoryPort.findByIdForRead(id)).thenReturn(Optional.of(user));

        assertThat(service.getById(id)).isSameAs(user);
        org.mockito.Mockito.verify(userRepositoryPort, org.mockito.Mockito.never()).findById(id);
    }
}
