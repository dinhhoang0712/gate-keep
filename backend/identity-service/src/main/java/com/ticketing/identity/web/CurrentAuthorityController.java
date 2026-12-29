package com.ticketing.identity.web;

import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.web.dto.CurrentAuthorityResponse;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import lombok.RequiredArgsConstructor;

/** Private, read-only authority projection for the Ticketing service. */
@RestController
@RequiredArgsConstructor
public class CurrentAuthorityController {

    private static final String SERVICE_CREDENTIAL_HEADER = "X-Ticketing-Service-Credential";

    private final UserRepositoryPort userRepository;

    @Value("${security.internal.authority.shared-secret:}")
    private String configuredServiceCredential;

    /** WP12-09: the Audit Service's OWN credential for this endpoint, so it can be rotated or revoked without touching the Ticketing one. Optional. */
    @Value("${security.internal.authority.audit-secret:}")
    private String configuredAuditCredential;

    @PostMapping("/internal/v1/authority/check")
    public CurrentAuthorityResponse check(
            @org.springframework.security.core.annotation.AuthenticationPrincipal Jwt userJwt,
            @RequestHeader(value = SERVICE_CREDENTIAL_HEADER, required = false) String serviceCredential) {
        if (!validServiceCredential(serviceCredential)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid service credential");
        }
        if (userJwt == null || userJwt.getSubject() == null || userJwt.getSubject().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid user JWT is required");
        }

        User user = userRepository.findByEmail(userJwt.getSubject().trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable");
        }

        // A token that carries uid must agree with the account its subject resolves to; a mismatch is never papered over.
        String tokenUid = userJwt.getClaimAsString("uid");
        if (tokenUid != null && !tokenUid.equalsIgnoreCase(String.valueOf(user.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable");
        }
        return new CurrentAuthorityResponse(
                user.getStatus(),
                user.getRoles().stream().sorted(Comparator.naturalOrder()).toList(),
                user.isEmailVerified(),
                user.getId());
    }

    private boolean validServiceCredential(String supplied) {
        if (supplied == null || supplied.isBlank()) {
            return false;
        }
        boolean ticketing = matches(configuredServiceCredential, supplied);
        boolean audit = matches(configuredAuditCredential, supplied); // both always evaluated: no early exit on the first match
        return ticketing | audit;
    }

    private static boolean matches(String configured, String supplied) {
        if (configured == null || configured.length() < 32) {
            return false; // an unset or weak credential never authenticates anything
        }
        return MessageDigest.isEqual(configured.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }
}
