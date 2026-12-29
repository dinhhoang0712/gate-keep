package com.ticketing.audit.contract;

/** Outcome member of the envelope. DENIED = refused by policy/authorization/credentials; FAILURE = system or processing error; OBSERVED = recorded without a decision. */
public enum AuditOutcome { SUCCESS, FAILURE, DENIED, OBSERVED }
