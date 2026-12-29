package com.ticketing.shared.web.error;

import com.ticketing.catalog.domain.exception.EmailNotVerifiedException;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.CouponAlreadyExistsException;
import com.ticketing.catalog.domain.exception.WaitlistEntryNotFoundException;
import com.ticketing.catalog.domain.exception.WaitlistException;
import com.ticketing.catalog.domain.exception.CouponNotFoundException;
import com.ticketing.catalog.domain.exception.InvalidCouponException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException;
import com.ticketing.catalog.domain.exception.ReservationNotFoundException;
import com.ticketing.catalog.domain.exception.ReservationNotPayableException;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotResendableException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.exception.TooManyActiveReservationsException;
import com.ticketing.checkin.domain.exception.DeviceNotFoundException;
import com.ticketing.payment.domain.exception.ForceOutcomeNotAllowedException;
import com.ticketing.payment.domain.exception.PaymentEmailNotVerifiedException;
import com.ticketing.payment.domain.exception.InvalidPaymentInputException;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * Maps domain/validation exceptions to HTTP status codes.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleStatus(org.springframework.web.server.ResponseStatusException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        return ResponseEntity.status(status).body(ErrorResponse.of(status, ex.getReason() == null ? status.getReasonPhrase() : ex.getReason()));
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleUploadSize(org.springframework.web.multipart.MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ErrorResponse.of(HttpStatus.PAYLOAD_TOO_LARGE, "Ảnh bìa tối đa 5 MB."));
    }

    @ExceptionHandler({WaitlistEntryNotFoundException.class, CouponNotFoundException.class, EventNotFoundException.class, TicketTypeNotFoundException.class, TicketNotFoundException.class,
            DeviceNotFoundException.class, ReservationNotFoundException.class})
    public ResponseEntity<ErrorResponse> handleNotFound(RuntimeException ex) {
        log.warn("Not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(HttpStatus.NOT_FOUND, ex.getMessage()));
    }

    /** FR-CHK-09 / PD-13: protocol conflict; the body never mentions the earlier record's ticket or outcome. */
    @ExceptionHandler(com.ticketing.checkin.domain.exception.CheckinRequestConflictException.class)
    public ResponseEntity<ErrorResponse> handleCheckinConflict(com.ticketing.checkin.domain.exception.CheckinRequestConflictException ex) {
        log.warn("Check-in request identity conflict");
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage(), "CHECKIN_REQUEST_CONFLICT"));
    }

    @ExceptionHandler(com.ticketing.checkin.domain.exception.OfflineAuthorityException.class)
    public ResponseEntity<ErrorResponse> handleOfflineAuthority(com.ticketing.checkin.domain.exception.OfflineAuthorityException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case com.ticketing.checkin.domain.exception.OfflineAuthorityException.GATE_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE;
            case com.ticketing.checkin.domain.exception.OfflineAuthorityException.NOT_FOUND -> HttpStatus.NOT_FOUND;
            case com.ticketing.checkin.domain.exception.OfflineAuthorityException.EVIDENCE_REQUIRED,
                 com.ticketing.checkin.domain.exception.OfflineAuthorityException.INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case com.ticketing.checkin.domain.exception.OfflineAuthorityException.EVENT_NOT_ELIGIBLE,
                 com.ticketing.checkin.domain.exception.OfflineAuthorityException.DEVICE_NOT_ELIGIBLE -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.CONFLICT;
        };
        log.warn("Offline authority refused: {}", ex.getCode());
        return ResponseEntity.status(status).body(ErrorResponse.of(status, ex.getMessage(), ex.getCode()));
    }

    /** Sync v2 / lease / bundle batch-level refusal (sync-contract-v2-frozen.json): nothing was stored. */
    @ExceptionHandler(com.ticketing.checkin.domain.exception.OfflineSyncException.class)
    public ResponseEntity<ErrorResponse> handleOfflineSync(com.ticketing.checkin.domain.exception.OfflineSyncException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case com.ticketing.checkin.domain.exception.OfflineSyncException.DEVICE_NOT_FOUND -> HttpStatus.UNAUTHORIZED;
            case com.ticketing.checkin.domain.exception.OfflineSyncException.DEVICE_REVOKED,
                 com.ticketing.checkin.domain.exception.OfflineSyncException.AUTHORITY_NOT_ACTIVE -> HttpStatus.FORBIDDEN;
            case com.ticketing.checkin.domain.exception.OfflineSyncException.BATCH_CONFLICT -> HttpStatus.CONFLICT;
            case com.ticketing.checkin.domain.exception.OfflineSyncException.BUNDLE_NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_REQUEST;
        };
        log.warn("Offline sync refused: {}", ex.getCode());
        return ResponseEntity.status(status).body(ErrorResponse.of(status, ex.getMessage(), ex.getCode()));
    }

    @ExceptionHandler(TicketTypeSoldOutException.class)
    public ResponseEntity<ErrorResponse> handleSoldOut(TicketTypeSoldOutException ex) {
        log.warn("Sold out: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(TooManyActiveReservationsException.class)
    public ResponseEntity<ErrorResponse> handleTooManyReservations(TooManyActiveReservationsException ex) {
        log.warn("Reservation cap hit: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(ErrorResponse.of(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage()));
    }

    @ExceptionHandler(TicketNotResendableException.class)
    public ResponseEntity<ErrorResponse> handleNotResendable(TicketNotResendableException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(ReservationNotPayableException.class)
    public ResponseEntity<ErrorResponse> handleNotPayable(ReservationNotPayableException ex) {
        log.warn("Reservation not payable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(com.ticketing.catalog.domain.exception.ReservationNotCancellableException.class)
    public ResponseEntity<ErrorResponse> handleNotCancellable(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(WaitlistException.class)
    public ResponseEntity<ErrorResponse> handleWaitlist(WaitlistException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(InvalidCouponException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCoupon(InvalidCouponException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ErrorResponse.of(HttpStatus.BAD_REQUEST, ex.getMessage(), "COUPON_INVALID"));
    }

    @ExceptionHandler(CouponAlreadyExistsException.class)
    public ResponseEntity<ErrorResponse> handleCouponExists(CouponAlreadyExistsException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(TicketNotTransferableException.class)
    public ResponseEntity<ErrorResponse> handleNotTransferable(TicketNotTransferableException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage(), ex.getCode()));
    }

    @ExceptionHandler(EmailNotVerifiedException.class)
    public ResponseEntity<ErrorResponse> handleEmailNotVerified(EmailNotVerifiedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of(HttpStatus.FORBIDDEN, ex.getMessage()));
    }

    @ExceptionHandler(ManagementForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleManagementForbidden(ManagementForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of(HttpStatus.FORBIDDEN, ex.getMessage()));
    }

    @ExceptionHandler({InvalidEventInputException.class, org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> handleInvalidInput(Exception ex) {
        String message = ex instanceof InvalidEventInputException ? ex.getMessage() : "Dữ liệu yêu cầu không hợp lệ.";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ErrorResponse.of(HttpStatus.BAD_REQUEST, message));
    }

    @ExceptionHandler(com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException.class)
    public ResponseEntity<ErrorResponse> handleQuotaConflict(com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage(), ex.getCode()));
    }

    @ExceptionHandler({EventNotOpenException.class, InvalidEventChangeException.class})
    public ResponseEntity<ErrorResponse> handleEventRules(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(com.ticketing.payment.domain.exception.PaymentMethodForbiddenException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodForbidden(com.ticketing.payment.domain.exception.PaymentMethodForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of(HttpStatus.FORBIDDEN, ex.getMessage()));
    }

    @ExceptionHandler(com.ticketing.payment.domain.exception.PaymentMethodConflictException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodConflict(com.ticketing.payment.domain.exception.PaymentMethodConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(InvalidPaymentInputException.class)
    public ResponseEntity<ErrorResponse> handleInvalidPaymentInput(InvalidPaymentInputException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ErrorResponse.of(HttpStatus.BAD_REQUEST, ex.getMessage()));
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    public ResponseEntity<ErrorResponse> handlePaymentNotFound(PaymentNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorResponse.of(HttpStatus.NOT_FOUND, ex.getMessage()));
    }

    @ExceptionHandler(PaymentNotRefundableException.class)
    public ResponseEntity<ErrorResponse> handleNotRefundable(PaymentNotRefundableException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(com.ticketing.payment.domain.exception.PaymentMethodUnavailableException.class)
    public ResponseEntity<ErrorResponse> handlePaymentMethodUnavailable(com.ticketing.payment.domain.exception.PaymentMethodUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage()));
    }

    @ExceptionHandler(PaymentEmailNotVerifiedException.class)
    public ResponseEntity<ErrorResponse> handlePaymentEmailNotVerified(PaymentEmailNotVerifiedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of(HttpStatus.FORBIDDEN, ex.getMessage()));
    }

    @ExceptionHandler(ForceOutcomeNotAllowedException.class)
    public ResponseEntity<ErrorResponse> handleForceOutcome(ForceOutcomeNotAllowedException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ErrorResponse.of(HttpStatus.BAD_REQUEST, ex.getMessage()));
    }

    @ExceptionHandler(InvalidTicketStatusTransitionException.class)
    public ResponseEntity<ErrorResponse> handleInvalidTransition(InvalidTicketStatusTransitionException ex) {
        log.warn("Invalid status transition: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT, ex.getMessage(), "ILLEGAL_STATUS_TRANSITION"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST, message));
    }

    /** Method-level (@Validated) parameter constraints - e.g. CheckinController's batch size
     * limit - land here instead of MethodArgumentNotValidException, which only covers @Valid
     * on a single @RequestBody object. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations().stream()
                .map(violation -> violation.getMessage())
                .collect(Collectors.joining(", "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST, message));
    }

    /** D-11: waiting for a lock exceeded the bounded {@code lock_timeout}; the transaction rolled back, nothing changed. */
    @ExceptionHandler({org.springframework.dao.PessimisticLockingFailureException.class, jakarta.persistence.PessimisticLockException.class,
            jakarta.persistence.LockTimeoutException.class})
    public ResponseEntity<ErrorResponse> handleLockTimeout(Exception ex) {
        log.warn("Lock wait exceeded, asking the client to retry: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "2")
                .body(ErrorResponse.of(HttpStatus.SERVICE_UNAVAILABLE, "The system is busy, please retry in a moment."));
    }
}
