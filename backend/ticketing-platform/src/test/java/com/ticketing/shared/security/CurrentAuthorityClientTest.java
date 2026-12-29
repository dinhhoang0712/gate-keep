package com.ticketing.shared.security;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CurrentAuthorityClientTest {

    private static final String SERVICE_SECRET = "test-only-current-authority-secret-value";

    @Test
    void forwardsOnlyTheBearerJwtAndServiceCredentialAndReadsCurrentProjection() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://identity.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://identity.test/internal/v1/authority/check"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer synthetic.jwt"))
                .andExpect(header("X-Ticketing-Service-Credential", SERVICE_SECRET))
                .andRespond(withSuccess("""
                        {"status":"ACTIVE","roles":["USER"],"emailVerified":true}
                        """, MediaType.APPLICATION_JSON));

        CurrentAuthority authority = new CurrentAuthorityClient(builder.build(), SERVICE_SECRET).resolve(jwt());

        assertThat(authority).isEqualTo(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        server.verify();
    }

    @Test
    void readsTheStableAccountIdWhenIdentityReturnsIt() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://identity.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://identity.test/internal/v1/authority/check"))
                .andRespond(withSuccess("""
                        {"status":"ACTIVE","roles":["ADMIN"],"emailVerified":true,"userId":"3f2b8c52-7a64-4c0e-9d57-0c1c2a9d4e11","futureField":1}
                        """, MediaType.APPLICATION_JSON));

        CurrentAuthority authority = new CurrentAuthorityClient(builder.build(), SERVICE_SECRET).resolve(jwt());

        assertThat(authority.userId()).hasToString("3f2b8c52-7a64-4c0e-9d57-0c1c2a9d4e11");
    }

    @Test
    void preservesAccountDenialAndMapsDependencyFailuresTo503() {
        RestClient.Builder forbiddenBuilder = RestClient.builder().baseUrl("http://identity.test");
        MockRestServiceServer forbiddenServer = MockRestServiceServer.bindTo(forbiddenBuilder).build();
        forbiddenServer.expect(requestTo("http://identity.test/internal/v1/authority/check"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> new CurrentAuthorityClient(forbiddenBuilder.build(), SERVICE_SECRET).resolve(jwt()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(403);

        RestClient.Builder errorBuilder = RestClient.builder().baseUrl("http://identity.test");
        MockRestServiceServer errorServer = MockRestServiceServer.bindTo(errorBuilder).build();
        errorServer.expect(requestTo("http://identity.test/internal/v1/authority/check"))
                .andRespond(withServerError());
        assertThatThrownBy(() -> new CurrentAuthorityClient(errorBuilder.build(), SERVICE_SECRET).resolve(jwt()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(503);
    }

    @Test
    void mapsMalformedAuthorityProjectionTo503() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://identity.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://identity.test/internal/v1/authority/check"))
                .andRespond(withSuccess("{\"status\":\"ACTIVE\",\"roles\":null}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> new CurrentAuthorityClient(builder.build(), SERVICE_SECRET).resolve(jwt()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(503);
    }

    private static Jwt jwt() {
        Instant now = Instant.now();
        return Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject("admin@example.test")
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }
}
