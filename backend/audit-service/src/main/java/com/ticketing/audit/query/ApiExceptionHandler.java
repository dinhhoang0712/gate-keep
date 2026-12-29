package com.ticketing.audit.query;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** problem+json style errors (doc 17). Request values are never echoed. */
@RestControllerAdvice(basePackages = "com.ticketing.audit.query")
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    public static Map<String, Object> problem(HttpStatus status, String code) {
        return com.ticketing.audit.security.ProblemJson.problem(status, code);
    }

    private static ResponseEntity<Map<String, Object>> respond(HttpStatus status, String code) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(status, code));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException e) {
        return respond(e.status(), e.code());
    }

    @ExceptionHandler(QueryTimeoutException.class)
    ResponseEntity<Map<String, Object>> timeout(QueryTimeoutException e) {
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "QUERY_TIMEOUT");
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, Object>> db(DataAccessException e) {
        log.warn("Audit query failed: {}", e.getClass().getSimpleName());
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "STORE_UNAVAILABLE"); // never partial data
    }

    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    ResponseEntity<Map<String, Object>> badRequest(Exception e) {
        return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
    }
}
