package com.ticketing.shared.web.error;

import com.ticketing.catalog.domain.exception.InvalidCouponException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/** WP-BE-01 / GAP-11: a rejected coupon is HTTP 400 with the stable machine code COUPON_INVALID (BA 26-Validation-Errors). */
class CouponInvalidErrorCodeTest {

    @Test
    void invalidCouponIsBadRequestWithStableCodeAndKeepsMessage() {
        ResponseEntity<ErrorResponse> response = new GlobalExceptionHandler()
                .handleInvalidCoupon(new InvalidCouponException("Coupon has expired"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("COUPON_INVALID");
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().message()).contains("Coupon has expired");
    }
}
