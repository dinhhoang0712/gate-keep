package com.ticketing.identity.application.service;

import com.ticketing.identity.domain.exception.InvalidRequestException;

final class ValidationPolicy {
    private ValidationPolicy() {
    }

    static String normalizeFullName(String fullName) {
        if (fullName == null) {
            throw new InvalidRequestException("fullName is required");
        }
        String normalized = fullName.trim();
        int length = normalized.codePointCount(0, normalized.length());
        if (length < 1 || length > 120) {
            throw new InvalidRequestException("fullName must contain 1 to 120 characters");
        }
        return normalized;
    }

    static void validatePassword(String password) {
        if (password == null) {
            throw new InvalidRequestException("password is required");
        }
        int length = password.codePointCount(0, password.length());
        if (length < 8 || length > 128) {
            throw new InvalidRequestException("password must contain 8 to 128 characters");
        }
    }

    static String normalizeEmail(String email) {
        if (email == null) {
            throw new InvalidRequestException("email is required");
        }
        String normalized = email.trim();
        if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > 254) {
            throw new InvalidRequestException("email must contain 1 to 254 characters");
        }
        return normalized.toLowerCase(java.util.Locale.ROOT);
    }
}
