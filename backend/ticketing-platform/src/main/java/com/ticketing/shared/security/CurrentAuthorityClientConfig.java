package com.ticketing.shared.security;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class CurrentAuthorityClientConfig {

    @Bean
    CurrentAuthorityClient currentAuthorityClient(
            RestClient.Builder builder,
            @Value("${security.current-authority.base-url:http://localhost:8087}") String baseUrl,
            @Value("${security.current-authority.shared-secret:}") String serviceCredential,
            @Value("${security.current-authority.connect-timeout-ms:250}") long connectTimeoutMs,
            @Value("${security.current-authority.read-timeout-ms:750}") long readTimeoutMs,
            @Value("${security.current-authority.max-concurrent-requests:64}") int maxConcurrentRequests) {
        if (connectTimeoutMs < 1 || readTimeoutMs < 1) {
            throw new IllegalArgumentException("Current authority timeouts must be positive");
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
        return new CurrentAuthorityClient(restClient, serviceCredential, maxConcurrentRequests);
    }

}
