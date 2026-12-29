package com.gatekeep.identity.application.port;

import com.gatekeep.identity.domain.model.User;
import java.util.UUID;

/** ROLE_ADMIN only - see web.AdminUserController. */
public interface GetUserByIdUseCase {

    User getById(UUID id);
}
