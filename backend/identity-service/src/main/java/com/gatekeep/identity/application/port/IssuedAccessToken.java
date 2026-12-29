package com.gatekeep.identity.application.port;

public record IssuedAccessToken(String token, long expiresInSeconds) {
}
