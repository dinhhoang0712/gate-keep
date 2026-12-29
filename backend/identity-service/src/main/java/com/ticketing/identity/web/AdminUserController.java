package com.ticketing.identity.web;

import com.ticketing.identity.application.port.GetUserByIdUseCase;
import com.ticketing.identity.application.port.ListUsersUseCase;
import com.ticketing.identity.application.port.UpdateUserRolesUseCase;
import com.ticketing.identity.application.port.UpdateUserStatusUseCase;
import com.ticketing.identity.domain.exception.InvalidRequestException;
import com.ticketing.identity.web.dto.UpdateRolesRequest;
import com.ticketing.identity.web.dto.UpdateStatusRequest;
import com.ticketing.identity.web.dto.AdminUserResponse;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import com.ticketing.identity.domain.model.UserStatus;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;

/**
 * ROLE_ADMIN-only user management - every route under /api/user/admin/** requires that authority
 * (see config.SecurityConfig), the same {@code roles} claim -> {@code ROLE_*} convention product-
 * service/inventory-service/review-promotion-service use for their own admin-gated routes.
 */
@RestController
@RequestMapping("/api/user/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final ListUsersUseCase listUsersUseCase;
    private final GetUserByIdUseCase getUserByIdUseCase;
    private final UpdateUserStatusUseCase updateUserStatusUseCase;
    private final UpdateUserRolesUseCase updateUserRolesUseCase;

    @GetMapping
    public Page<AdminUserResponse> list(Pageable pageable,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) String role,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String sort) {
        if (pageable.getPageNumber() < 0 || pageable.getPageSize() < 1) {
            throw new InvalidRequestException("page and size must be positive");
        }
        int size = Math.min(pageable.getPageSize(), 100);
        Pageable stablePage = PageRequest.of(pageable.getPageNumber(), size, sortFor(sort));
        String roleFilter = role == null || role.isBlank() ? null : role.trim().toUpperCase(java.util.Locale.ROOT);
        if (roleFilter != null && !java.util.Set.of("USER", "ORGANIZER", "ADMIN").contains(roleFilter)) {
            throw new InvalidRequestException("role must be USER, ORGANIZER or ADMIN");
        }
        UserStatus statusFilter = null;
        if (status != null && !status.isBlank()) {
            try {
                statusFilter = UserStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException("status must be ACTIVE or LOCKED");
            }
        }
        String qFilter = q == null || q.isBlank() ? null : q;
        if (qFilter != null && qFilter.length() > 100) {
            throw new InvalidRequestException("q must be at most 100 characters");
        }
        if (qFilter == null && roleFilter == null && statusFilter == null) {
            return listUsersUseCase.list(stablePage).map(AdminUserResponse::from);
        }
        return listUsersUseCase.search(qFilter, roleFilter, statusFilter, stablePage).map(AdminUserResponse::from);
    }

    /**
     * Whitelisted ordering (the client never names a column). Default {@code newest}: newest registrations first, so a person who just signed
     * up is on page one. {@code id} is the tie-breaker that keeps pagination stable when two accounts share a timestamp.
     */
    static Sort sortFor(String sort) {
        String key = sort == null || sort.isBlank() ? "newest" : sort.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (key) {
            case "newest" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            case "oldest" -> Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
            case "email" -> Sort.by(Sort.Order.asc("email"), Sort.Order.asc("id"));
            default -> throw new InvalidRequestException("sort must be newest, oldest or email");
        };
    }

    @GetMapping("/{id}")
    public AdminUserResponse getById(@PathVariable UUID id) {
        return AdminUserResponse.from(getUserByIdUseCase.getById(id));
    }

    @PatchMapping("/{id}/status")
    public AdminUserResponse updateStatus(@PathVariable UUID id, @Valid @RequestBody UpdateStatusRequest request) {
        return AdminUserResponse.from(updateUserStatusUseCase.updateStatus(id, request.status()));
    }

    @PatchMapping("/{id}/roles")
    public AdminUserResponse updateRoles(@PathVariable UUID id, @Valid @RequestBody UpdateRolesRequest request) {
        return AdminUserResponse.from(updateUserRolesUseCase.updateRoles(id, request.roles()));
    }
}
