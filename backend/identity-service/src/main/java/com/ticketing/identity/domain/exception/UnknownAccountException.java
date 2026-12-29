package com.ticketing.identity.domain.exception;

/**
 * "No account for this email". Same HTTP outcome and message as a wrong password (it IS an {@link InvalidCredentialsException}), so the response never
 * reveals whether the email is registered; the subtype exists only so the audit layer can record the right reason internally.
 */
public class UnknownAccountException extends InvalidCredentialsException {
    public UnknownAccountException(String message) {
        super(message);
    }
}
