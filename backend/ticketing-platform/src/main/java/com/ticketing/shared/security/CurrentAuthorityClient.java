package com.ticketing.shared.security;

import java.util.List;
import java.util.concurrent.Semaphore;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Bounded, uncached client for Identity's private authority projection. */
public class CurrentAuthorityClient {

    private static final String SERVICE_CREDENTIAL_HEADER = "X-Ticketing-Service-Credential";

    private final org.springframework.web.client.RestClient restClient;
    private final String serviceCredential;
    private final Semaphore concurrentRequests;

    public CurrentAuthorityClient(org.springframework.web.client.RestClient restClient, String serviceCredential) {
        this(restClient, serviceCredential, 64);
    }

    public CurrentAuthorityClient(org.springframework.web.client.RestClient restClient, String serviceCredential,
                                  int maxConcurrentRequests) {
        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("maxConcurrentRequests must be positive");
        }
        this.restClient = restClient;
        this.serviceCredential = serviceCredential;
        this.concurrentRequests = new Semaphore(maxConcurrentRequests, true);
    }

    public CurrentAuthority resolve(Jwt userJwt) {
        if (serviceCredential == null || serviceCredential.length() < 32) {
            throw unavailable();
        }
        if (!concurrentRequests.tryAcquire()) {
            throw unavailable();
        }
        try {
            CurrentAuthority authority = restClient.post()
                    .uri("/internal/v1/authority/check")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt.getTokenValue())
                    .header(SERVICE_CREDENTIAL_HEADER, serviceCredential)
                    .retrieve()
                    .body(CurrentAuthority.class);
            if (authority == null || authority.status() == null || authority.roles() == null || authority.roles().isEmpty()
                    || authority.roles().stream().anyMatch(role -> !List.of("USER", "ADMIN", "ORGANIZER").contains(role))) {
                throw unavailable();
            }
            if (!"ACTIVE".equals(authority.status())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable");
            }
            return authority;
        } catch (HttpStatusCodeException ex) {
            HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
            if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
                throw new ResponseStatusException(status, "Current account authority denied");
            }
            throw unavailable();
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw unavailable();
        } finally {
            concurrentRequests.release();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Current account authority is unavailable");
    }

}
