package com.ticketing.identity.web.dto;

import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Administrative projection of a user: the six self-profile fields plus the persisted account
 * creation instant ({@code users.created_at}, serialized as ISO 8601 UTC). Used only by the
 * ADMIN-only {@code /api/admin/users} endpoints; the self-profile {@link UserResponse} is
 * intentionally unchanged.
 */
public record AdminUserResponse(
        UUID id,
        String email,
        String fullName,
        Set<String> roles,
        UserStatus status,
        boolean emailVerified,
        Instant createdAt
) {
    public static AdminUserResponse from(User user) {
        return new AdminUserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRoles(),
                user.getStatus(),
                user.isEmailVerified(),
                user.getCreatedAt()
        );
    }
}
