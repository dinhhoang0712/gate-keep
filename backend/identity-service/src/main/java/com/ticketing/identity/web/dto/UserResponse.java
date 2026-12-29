package com.ticketing.identity.web.dto;

import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Response body for register/me/admin-user endpoints. The frontend only ever renders email/
 * fullName, and email verification state. The profile projection is intentionally limited
 * to the six fields allowed by PD-18.
 */
public record UserResponse(
        UUID id,
        String email,
        String fullName,
        Set<String> roles,
        UserStatus status,
        boolean emailVerified
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRoles(),
                user.getStatus(),
                user.isEmailVerified()
        );
    }
}
