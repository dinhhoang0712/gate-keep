package com.ticketing.audit.contract;

/** A rejection with a stable machine code (see canonicalization-vectors.json). The message never echoes input content. */
public final class ContractException extends RuntimeException {
    private final String code;

    public ContractException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
