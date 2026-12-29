package com.gatekeep.identity.application.port;

public record LoginCommand(String email, String rawPassword) {
}
