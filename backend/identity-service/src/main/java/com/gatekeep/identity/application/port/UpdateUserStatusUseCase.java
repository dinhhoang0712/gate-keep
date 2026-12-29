package com.gatekeep.identity.application.port;

import com.gatekeep.identity.domain.model.User;
import com.gatekeep.identity.domain.model.UserStatus;
import java.util.UUID;

/**
 * ROLE_ADMIN only - manual lock/unlock. Setting status back to ACTIVE also resets the failed-login
 * counter, matching what a successful password reset does, so an admin unlock is never immediately
 * re-locked by the same stale attempt count.
 */
public interface UpdateUserStatusUseCase {

    User updateStatus(UUID id, UserStatus status);
}
