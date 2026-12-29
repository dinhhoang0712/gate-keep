package com.gatekeep.identity.application.port;

import com.gatekeep.identity.domain.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** ROLE_ADMIN only - see web.AdminUserController. */
public interface ListUsersUseCase {

    Page<User> list(Pageable pageable);

    /** Filtered listing; null filters are ignored. */
    Page<User> search(String q, String role, com.gatekeep.identity.domain.model.UserStatus status, Pageable pageable);
}
