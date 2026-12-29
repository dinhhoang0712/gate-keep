package com.ticketing.audit.query;

import org.springframework.http.HttpStatus;

/** A client-visible failure with a closed code. Messages never echo request values. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code) {
        super(code, null, false, false);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
