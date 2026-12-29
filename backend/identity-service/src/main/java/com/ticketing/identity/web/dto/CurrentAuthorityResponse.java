package com.ticketing.identity.web.dto;

import com.ticketing.identity.domain.model.UserStatus;

import java.util.List;

public record CurrentAuthorityResponse(UserStatus status, List<String> roles, boolean emailVerified, java.util.UUID userId) {
}
