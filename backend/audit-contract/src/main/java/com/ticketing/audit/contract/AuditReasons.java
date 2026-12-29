package com.ticketing.audit.contract;

/**
 * Reason codes shared by the sources. Only the codes that more than one place relies on are listed; a source may add a service-specific code but
 * must document it in the event catalog. Reason codes are bounded constants, never request-supplied text.
 */
public final class AuditReasons {
    public static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";
    public static final String UNKNOWN_ACCOUNT = "UNKNOWN_ACCOUNT";
    public static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
    public static final String ACCOUNT_THROTTLED = "ACCOUNT_THROTTLED";
    public static final String RATE_LIMITED = "RATE_LIMITED";
    public static final String INVALID_TOKEN = "INVALID_TOKEN";
    public static final String INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN";
    public static final String PASSWORD_POLICY = "PASSWORD_POLICY";
    public static final String EMAIL_ALREADY_REGISTERED = "EMAIL_ALREADY_REGISTERED";
    public static final String LAST_ADMIN_PROTECTION = "LAST_ADMIN_PROTECTION";
    public static final String TARGET_NOT_FOUND = "TARGET_NOT_FOUND";
    public static final String UNEXPECTED_ERROR = "UNEXPECTED_ERROR";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    public static final String ANONYMOUS_DENIAL_OVERFLOW = "ANONYMOUS_DENIAL_OVERFLOW";

    private AuditReasons() {
    }
}
