package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.WaitlistUseCase;
import com.ticketing.catalog.domain.exception.EmailNotVerifiedException;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** TC-WLT-01-04 (BATCH-09 GAP-B09-02): an ACTIVE but unverified account is refused with 403 before anything is created. */
class WaitlistControllerVerifiedEmailTest {

    private static Jwt jwt(Boolean verified) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "none").subject("Buyer@X.com")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (verified != null) {
            b.claim("email_verified", verified);
        }
        return b.build();
    }

    @Test
    void anUnverifiedBuyerGets403AndNoWaitlistEntryIsRequested() {
        WaitlistUseCase useCase = mock(WaitlistUseCase.class);
        WaitlistController controller = new WaitlistController(useCase);
        ReflectionTestUtils.setField(controller, "requireVerifiedEmail", true);
        var body = new WaitlistController.JoinWaitlistRequest(1, "B", "b@x.com");

        for (Boolean claim : new Boolean[]{false, null}) {
            assertThatThrownBy(() -> controller.join(UUID.randomUUID(), body, jwt(claim), null))
                    .isInstanceOf(EmailNotVerifiedException.class)
                    .satisfies(ex -> assertThat(new GlobalExceptionHandler().handleEmailNotVerified((EmailNotVerifiedException) ex).getStatusCode())
                            .isEqualTo(HttpStatus.FORBIDDEN));
        }
        verifyNoInteractions(useCase);
    }

    @Test
    void leavingAnExistingEntryIsNotBlockedByTheVerificationRule() {
        WaitlistUseCase useCase = mock(WaitlistUseCase.class);
        WaitlistController controller = new WaitlistController(useCase);
        ReflectionTestUtils.setField(controller, "requireVerifiedEmail", true);
        // AC-WLT-02-06: DELETE has no verification gate - it reaches the use case (which then returns the entry or 404s on ownership)
        assertThatThrownBy(() -> controller.leave(UUID.randomUUID(), jwt(false))).isNotInstanceOf(EmailNotVerifiedException.class);
    }
}
