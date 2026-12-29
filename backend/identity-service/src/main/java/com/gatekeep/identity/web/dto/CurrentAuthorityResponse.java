package com.gatekeep.identity.web.dto;

import com.gatekeep.identity.domain.model.UserStatus;

import java.util.List;

public record CurrentAuthorityResponse(UserStatus status, List<String> roles, boolean emailVerified, java.util.UUID userId) {
}
