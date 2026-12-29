package com.gatekeep.catalog.domain.exception;

public class InvalidEventChangeException extends RuntimeException {
    public InvalidEventChangeException(String message) {
        super(message);
    }
}
