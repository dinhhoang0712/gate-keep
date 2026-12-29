package com.ticketing.audit.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Only {@code /api/admin/audit/**} (ADMIN) and the health/info probes are reachable; everything else is denied. There is no write path to
 * audit_events through HTTP. JWTs are verified against Identity's JWKS; the role decision itself is made by {@link AdminAuthorityFilter}.
 */
@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication(type = org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableConfigurationProperties(AuditSecurityProperties.class)
public class AuditSecurityConfiguration {

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder auditJwtDecoder(AuditSecurityProperties p) {
        return NimbusJwtDecoder.withJwkSetUri(p.getJwkSetUri()).build();
    }

    @Bean
    @ConditionalOnMissingBean(AuthorityResolver.class)
    AuthorityResolver identityAuthorityResolver(AuditSecurityProperties p) {
        return new IdentityAuthorityResolver(p);
    }

    /** The authority filter is created here and NOT exposed as a bean: a Filter bean would also be registered in the servlet container before Spring Security runs. */
    @Bean
    SecurityFilterChain auditSecurityFilterChain(HttpSecurity http, JwtDecoder decoder, AuthorityResolver resolver, SelfAuditRecorder selfAudit,
                                                 ObjectMapper json, ObjectProvider<MeterRegistry> meters,
                                                 @org.springframework.beans.factory.annotation.Value("${audit.management-port:-1}") int managementPort) throws Exception {
        AdminAuthorityFilter authorityFilter = new AdminAuthorityFilter(resolver, selfAudit, json, meters.getIfAvailable());
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        // The management port is a separate listener that is never published to the host nor proxied; only operations tooling in the compose network reaches it.
                        .requestMatchers(req -> managementPort > 0 && req.getLocalPort() == managementPort).permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers("/api/admin/audit/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> write(res, json, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED"))
                        .accessDeniedHandler((req, res, ex) -> write(res, json, HttpStatus.FORBIDDEN, "ADMIN_REQUIRED")))
                .addFilterAfter(authorityFilter, BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    private static void write(jakarta.servlet.http.HttpServletResponse res, ObjectMapper json, HttpStatus status, String code) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(res.getWriter(), ProblemJson.problem(status, code));
    }
}
