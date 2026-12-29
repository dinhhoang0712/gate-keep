package com.ticketing.catalog.domain.exception;

/** The request itself is invalid (HTTP 400). Lifecycle/business conflicts stay {@link InvalidEventChangeException} (HTTP 409). */
public class InvalidEventInputException extends RuntimeException {
    public InvalidEventInputException(String message) {
        super(message);
    }
}
