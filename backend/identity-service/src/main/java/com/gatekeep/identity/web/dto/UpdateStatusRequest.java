package com.gatekeep.identity.web.dto;

import com.gatekeep.identity.domain.model.UserStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateStatusRequest(
        @NotNull(message = "status is required") UserStatus status
) {
}
