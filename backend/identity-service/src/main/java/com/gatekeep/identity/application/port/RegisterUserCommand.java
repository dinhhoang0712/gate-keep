package com.gatekeep.identity.application.port;

public record RegisterUserCommand(String email, String rawPassword, String fullName) {
}
