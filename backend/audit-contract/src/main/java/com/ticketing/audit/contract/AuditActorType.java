package com.ticketing.audit.contract;

/** actor.type member of the envelope. An UNAUTHENTICATED actor always has a null id and is never represented as the owner of the target account. */
public enum AuditActorType { USER, DEVICE, SYSTEM, UNAUTHENTICATED }
