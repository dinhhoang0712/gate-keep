# 13 - Identity Integration

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Existing assets (VERIFIED)
`security_event` (2 types written), `admin_user_audit` (STATUS/ROLES, actor_email), `refresh_tokens.revoked_at`, `user_tokens.used_at`, outbox + relay without cleanup (not found), no correlation filter, JWT with `roles`/`email_verified`, JWKS endpoint.

## Proposed changes (BATCH-12; none made now)
| Item | Change | Contract impact |
|---|---|---|
| Source ledger + relay | New tables `audit_source_event` + `audit_delivery_state` and the lease relay of doc 27 | new migration (number per D-A17) |
| Role/status change | Emit `ROLE_CHANGED`/`ACCOUNT_STATUS_CHANGED` in the same tx as `appendAudit`; actor **id** added (today email) | none on API |
| Lockout / throttle | Emit from `AccountLockoutRecorder` (already `REQUIRES_NEW`) | none |
| Login success/failure | New SUPPLEMENTARY events; **no email stored**, only user id when known | none |
| Correlation id | Add a correlation filter equivalent to `CorrelationIdFilter` | none on API (header already exposed by CORS config in ticketing) |
| Legacy tables | `security_event`/`admin_user_audit` stay untouched; their historical rows are not imported by default (D-A18) | none |

## Consistency with FR-IDN-11/12
Audit records actor, target, before, after, in the same tx as the change, so a rolled-back conflicting reduction (409, AC-IDN-02-10) leaves no success event; the denied attempt is a separate `DENIED` event via `REQUIRES_NEW`.

## Not allowed
Passwords, hashes, tokens, `token_hash`, email addresses in the envelope. IP address only after D-A04.
