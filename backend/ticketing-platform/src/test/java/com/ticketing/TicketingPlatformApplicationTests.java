package com.ticketing;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Smoke test: the full application context (JPA against an in-memory H2 DB, this service's own
 * RSA QR-signing key generation, Spring Security's OAuth2 resource server verifying user-service's
 * JWKS, Kafka autoconfiguration with listener containers not auto-started, CORS) wires up cleanly
 * end to end. See src/test/resources/application.properties for why this uses H2 rather than the
 * real Postgres Testcontainers wiring in {@link TestcontainersConfiguration} (used instead by
 * {@code TestTicketingPlatformApplication} for local dev runs) - same rationale as order-service's own
 * equivalent test.
 */
// Close this class's Spring context (and with it its PostgreSQL/Kafka Testcontainers) as soon as the class finishes, so only
// one set of containers is alive at a time instead of one per cached context until the JVM exits.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
class TicketingPlatformApplicationTests {

	@Test
	void contextLoads() {
	}

}
