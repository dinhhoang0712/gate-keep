package com.ticketing.shared.security;

import java.util.List;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@TestConfiguration(proxyBeanMethods = false)
public class CurrentAuthorityTestConfiguration {

    @Bean
    @Primary
    CurrentAuthorityClient currentAuthorityClient() {
        CurrentAuthorityClient client = mock(CurrentAuthorityClient.class);
        when(client.resolve(any(Jwt.class))).thenAnswer(invocation -> {
            Jwt jwt = invocation.getArgument(0);
            List<String> roles = jwt.getClaimAsStringList("roles");
            if (roles == null || roles.isEmpty()) {
                roles = List.of("USER");
            }
            return new CurrentAuthority("ACTIVE", roles, Boolean.TRUE.equals(jwt.getClaim("email_verified")));
        });
        return client;
    }
}
