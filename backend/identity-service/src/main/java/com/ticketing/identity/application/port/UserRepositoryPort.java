package com.ticketing.identity.application.port;

import com.ticketing.identity.domain.model.User;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserRepositoryPort {

    User save(User user);

    Optional<User> findByEmail(String email);

    /** Row-locking read (SELECT ... FOR UPDATE): only valid inside a read-write transaction that is about to modify the user. */
    Optional<User> findById(UUID id);

    /** Plain read without a row lock; safe in read-only transactions (e.g. admin detail GET). */
    Optional<User> findByIdForRead(UUID id);

    boolean existsByEmail(String email);

    Page<User> findAll(Pageable pageable);

    /** Admin search: every filter is optional (null = not applied); {@code q} is a case-insensitive substring of email or full name. */
    Page<User> search(String q, String role, com.ticketing.identity.domain.model.UserStatus status, Pageable pageable);
}
