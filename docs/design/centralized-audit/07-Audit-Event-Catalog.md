# 07 - Audit Event Catalog

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

Full machine-readable list: `docs/qa/centralized-audit/audit-event-catalog.csv` (46 events). MANDATORY = failure to capture is an incident (see doc 08 policy); SUPPLEMENTARY = best effort, never blocks.

| Id | Source | Domain | Action | Resource | Outcomes | Class | Capture | Existing evidence today | Batch |
|---|---|---|---|---|---|---|---|---|---|
| AE-IDN-001 | identity | IDENTITY | USER_REGISTERED | USER | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | users row | B12 |
| AE-IDN-002 | identity | IDENTITY | LOGIN | USER | SUCCESS\|FAILURE\|DENIED | SUPPLEMENTARY | SOURCE_TX_OR_REQUIRES_NEW | none (counter + logs) | B12 |
| AE-IDN-003 | identity | IDENTITY | ACCOUNT_LOCKED | USER | SUCCESS | MANDATORY | REQUIRES_NEW | security_event ACCOUNT_LOCKOUT | B12 |
| AE-IDN-004 | identity | IDENTITY | ADMIN_PASSWORD_THROTTLED | USER | SUCCESS | MANDATORY | REQUIRES_NEW | security_event FINAL_ADMIN_PASSWORD_THROTTLE | B12 |
| AE-IDN-005 | identity | IDENTITY | ROLE_CHANGED | USER | SUCCESS\|DENIED\|FAILURE | MANDATORY | SOURCE_TX | admin_user_audit ROLES | B12 |
| AE-IDN-006 | identity | IDENTITY | ACCOUNT_STATUS_CHANGED | USER | SUCCESS\|DENIED\|FAILURE | MANDATORY | SOURCE_TX | admin_user_audit STATUS | B12 |
| AE-IDN-007 | identity | IDENTITY | PASSWORD_RESET_COMPLETED | USER | SUCCESS\|FAILURE | MANDATORY | SOURCE_TX | none (user_tokens.used_at) | B12 |
| AE-IDN-008 | identity | IDENTITY | REFRESH_TOKEN_REVOKED | USER | SUCCESS | SUPPLEMENTARY | SOURCE_TX | refresh_tokens.revoked_at | B12 |
| AE-EVT-001 | ticketing | CATALOG | EVENT_CREATED | EVENT | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | none | B09 |
| AE-EVT-002 | ticketing | CATALOG | EVENT_UPDATED | EVENT | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | none | B09 |
| AE-EVT-003 | ticketing | CATALOG | EVENT_PUBLISHED | EVENT | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | none | B09 |
| AE-EVT-004 | ticketing | CATALOG | EVENT_CANCELLED | EVENT | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | events.cancelled_* (V14) | B09 |
| AE-RSV-001 | ticketing | CATALOG | RESERVATION_CREATED | RESERVATION | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | tickets.status RESERVED | B09 |
| AE-RSV-002 | ticketing | CATALOG | RESERVATION_CONFIRMED | RESERVATION | SUCCESS | MANDATORY | SOURCE_TX | tickets.status ISSUED | B09 |
| AE-RSV-003 | ticketing | CATALOG | RESERVATION_EXPIRED_OR_CANCELLED | RESERVATION | SUCCESS | SUPPLEMENTARY | SOURCE_TX | tickets.status CANCELLED | B09 |
| AE-TKT-001 | ticketing | CATALOG | TICKET_ISSUED | TICKET | SUCCESS | MANDATORY | SOURCE_TX | tickets row + ticket-issued outbox | B09 |
| AE-TKT-002 | ticketing | CATALOG | TICKET_VOIDED | TICKET | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | tickets.status VOID (no actor) | B09 |
| AE-TKT-003 | ticketing | CATALOG | TICKET_TRANSFERRED | TICKET | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | tickets lineage V18 | B09 |
| AE-TKT-004 | ticketing | CATALOG | TICKET_REFUNDED | TICKET | SUCCESS | MANDATORY | SOURCE_TX | tickets.status REFUNDED | B09 |
| AE-PAY-001 | ticketing | PAYMENT | PAYMENT_CAPTURED_OR_CONFIRMED | PAYMENT | SUCCESS\|FAILURE | MANDATORY | SOURCE_TX | payment_requests + payment_provider_events | B10 |
| AE-PAY-002 | ticketing | PAYMENT | PAYMENT_REFUND_REQUESTED | PAYMENT | SUCCESS\|FAILURE\|DENIED | MANDATORY | SOURCE_TX | payment_provider_events OUTBOUND_REFUND | B10 |
| AE-PAY-003 | ticketing | PAYMENT | FINANCIAL_CASE_OPENED | FINANCIAL_CASE | SUCCESS | MANDATORY | SOURCE_TX | payment_financial_cases + payment_dispositions SYSTEM_OPENED | B10 |
| AE-PAY-004 | ticketing | PAYMENT | FINANCIAL_CASE_DISPOSITION | FINANCIAL_CASE | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | payment_dispositions (append-only) | B10 |
| AE-DEV-001 | ticketing | CHECKIN | DEVICE_REGISTERED | DEVICE | SUCCESS\|DENIED | MANDATORY | DERIVED_FROM_B07_RECORD (deterministic eventId) | checkin_devices.created_by | B07 |
| AE-DEV-002 | ticketing | CHECKIN | DEVICE_REVOKED | DEVICE | SUCCESS\|DENIED | MANDATORY | DERIVED_FROM_B07_RECORD (deterministic eventId = name-based UUID of device id + transition) | B07 CLOSURE-05 (OPEN): revoked_by or checkin_device_audit; today log only | B07 |
| AE-DEV-003 | ticketing | CHECKIN | DEVICE_AUTHENTICATED | DEVICE | SUCCESS\|FAILURE | SUPPLEMENTARY | DERIVED_FROM_RECORD | checkin_records DEVICE_NOT_FOUND/DEVICE_REVOKED | B07 |
| AE-ADM-001 | ticketing | CHECKIN | ADMISSION_ACCEPTED | ADMISSION | SUCCESS | MANDATORY | SOURCE_TX | checkin_records ACCEPTED | B07 |
| AE-ADM-002 | ticketing | CHECKIN | ADMISSION_REJECTED | ADMISSION | DENIED | MANDATORY | SOURCE_TX | checkin_records (INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, EVENT_*) | B07 |
| AE-ADM-003 | ticketing | CHECKIN | ADMISSION_DUPLICATE | ADMISSION | DENIED | MANDATORY | SOURCE_TX | checkin_records DUPLICATE | B07 |
| AE-ADM-004 | ticketing | CHECKIN | ADMISSION_IDEMPOTENT_REPLAY | ADMISSION | SUCCESS | SUPPLEMENTARY | SOURCE_TX_IF_NEW_EVIDENCE | none (exact replay adds no record, FR-CHK-08) | B07 |
| AE-ADM-005 | ticketing | CHECKIN | ADMISSION_IDEMPOTENCY_CONFLICT | ADMISSION | DENIED | MANDATORY | SOURCE_TX | CheckinRequestConflictException (not persisted as a record) | B07 |
| AE-ADM-006 | ticketing | CHECKIN | ADMISSION_REJECTED_UNAUTHENTICATED | ADMISSION | DENIED | MANDATORY | SOURCE_TX | checkin_records DEVICE_NOT_FOUND/DEVICE_REVOKED, device_id NULL | B07 |
| AE-OFF-001 | ticketing | OFFLINE | OFFLINE_AUTHORITY_DESIGNATED | OFFLINE_DESIGNATION | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | DESIGN ONLY (M8-1) | B08 |
| AE-OFF-002 | ticketing | OFFLINE | OFFLINE_AUTHORITY_TERMINATING | OFFLINE_DESIGNATION | SUCCESS | MANDATORY | SOURCE_TX | DESIGN ONLY | B08 |
| AE-OFF-003 | ticketing | OFFLINE | OFFLINE_AUTHORITY_CLOSED | OFFLINE_DESIGNATION | SUCCESS | MANDATORY | SOURCE_TX | DESIGN ONLY (M8-3) | B08 |
| AE-OFF-004 | ticketing | OFFLINE | CERTIFICATE_ISSUED | OFFLINE_CERTIFICATE | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | DESIGN ONLY (M8-2) | B08 |
| AE-OFF-005 | ticketing | OFFLINE | CERTIFICATE_SUPERSEDED | OFFLINE_CERTIFICATE | SUCCESS | SUPPLEMENTARY | SOURCE_TX | DESIGN ONLY | B08 |
| AE-OFF-006 | ticketing | OFFLINE | CLOCK_UNCERTAINTY_OBSERVED | DEVICE | SUCCESS | SUPPLEMENTARY | SOURCE_TX | client_checkin_at vs server_received_at | B08 |
| AE-OFF-007 | ticketing | OFFLINE | LOCAL_PROVISIONAL_ADMISSION_OBSERVED | ADMISSION | OBSERVED | MANDATORY | SOURCE_TX_ON_SYNC | DESIGN ONLY (device observation, never ACCEPTED) | B08 |
| AE-OFF-008 | ticketing | OFFLINE | SYNC_BATCH_RECEIVED | SYNC_BATCH | SUCCESS\|FAILURE | MANDATORY | SOURCE_TX | DESIGN ONLY (M8-4) | B08 |
| AE-OFF-009 | ticketing | OFFLINE | SYNC_BATCH_ACKNOWLEDGED | SYNC_BATCH | SUCCESS | MANDATORY | SOURCE_TX | DESIGN ONLY | B08 |
| AE-OFF-010 | ticketing | OFFLINE | SYNC_CONFLICT_DETECTED | SYNC_BATCH | DENIED | MANDATORY | SOURCE_TX | DESIGN ONLY | B08 |
| AE-OFF-011 | ticketing | OFFLINE | AUTHORITATIVE_ADMISSION_RESULT | ADMISSION | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | checkin_records (+source OFFLINE_SYNC, M8-5) | B08 |
| AE-AUD-001 | audit | AUDIT | AUDIT_SENSITIVE_READ | AUDIT_QUERY | SUCCESS\|DENIED | MANDATORY | SELF_EVENT_IN_AUDIT_EVENTS | none (event detail and correlation trace only; plain list search = metric) | B12 |
| AE-AUD-002 | audit | AUDIT | AUDIT_REPLAY_REQUESTED | AUDIT_REPLAY | SUCCESS\|DENIED | MANDATORY | SELF_EVENT_IN_AUDIT_EVENTS | none | B12 |
| AE-AUD-003 | audit | AUDIT | AUDIT_EXPORT_CREATED | AUDIT_EXPORT | SUCCESS\|DENIED | MANDATORY | SELF_EVENT_IN_AUDIT_EVENTS | none | B12 |
| AE-IDN-009 | identity | IDENTITY | EMAIL_VERIFIED | USER | SUCCESS\|FAILURE | SUPPLEMENTARY | SOURCE_TX | user_tokens.used_at | B12 |
| AE-IDN-010 | identity | IDENTITY | PASSWORD_RESET_REQUESTED | USER | SUCCESS\|DENIED | SUPPLEMENTARY | SOURCE_TX | user_tokens row | B12 |
| AE-IDN-011 | identity | IDENTITY | EMAIL_VERIFICATION_REQUESTED | USER | SUCCESS\|DENIED | SUPPLEMENTARY | SOURCE_TX | user_tokens row | B12 |
| AE-IDN-012 | identity | IDENTITY | TOKEN_REFRESHED | USER | SUCCESS\|DENIED | SUPPLEMENTARY | SOURCE_TX | refresh_tokens row | B12 |
| AE-CAT-001 | ticketing | CATALOG | TICKET_TYPE_CREATED | TICKET_TYPE | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | ticket_types row | B12 |
| AE-CAT-002 | ticketing | CATALOG | COUPON_CREATED | COUPON | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | coupons row | B12 |
| AE-CAT-003 | ticketing | CATALOG | COUPON_UPDATED | COUPON | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | coupons row | B12 |
| AE-CAT-004 | ticketing | CATALOG | GUESTS_INVITED | EVENT | SUCCESS\|DENIED | SUPPLEMENTARY | SOURCE_TX | guest tickets | B12 |
| AE-CAT-005 | ticketing | CATALOG | EVENT_IMAGE_UPLOADED | EVENT_IMAGE | SUCCESS\|DENIED | SUPPLEMENTARY | SOURCE_TX | image metadata | B12 |
| AE-CAT-006 | ticketing | CATALOG | TICKET_RESENT | TICKET | SUCCESS | SUPPLEMENTARY | SOURCE_TX | ticket_email_deliveries | B12 |
| AE-CAT-007 | ticketing | CATALOG | WAITLIST_ENTRY_CHANGED | WAITLIST_ENTRY | SUCCESS | SUPPLEMENTARY | SOURCE_TX | waitlist rows | B12 |
| AE-PAY-005 | ticketing | PAYMENT | FINANCIAL_CASE_ACKNOWLEDGED | FINANCIAL_CASE | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | case acknowledgement | B12 |
| AE-RPT-001 | ticketing | REPORTING | REPORT_EXPORTED | REPORT_EXPORT | SUCCESS\|DENIED | MANDATORY | SOURCE_TX | none | B12 |

> BATCH-12 consolidation: rows AE-IDN-009..012, AE-CAT-001..007, AE-PAY-005 and AE-RPT-001 were added during WP12-04/05 and are normative in `docs/qa/centralized-audit/audit-event-catalog.csv` (the same file is embedded in the `audit-contract` library). AE-EVT-001 now also allows DENIED (central HTTP 403 auditing); AE-RSV-001 is MANDATORY (approved mandatory DENIED reservation events). Coverage status per action: `docs/qa/centralized-audit/phase06/catalog-coverage-classification.csv`.

## Capture modes
- **SOURCE_TX**: ledger row in the same transaction as the business change.
- **REQUIRES_NEW**: separate transaction committed even when the business transaction rolls back (existing pattern: `AccountLockoutRecorder`).
- **DERIVED_FROM_RECORD**: emitted together with an existing authoritative record (e.g. a `checkin_records` rejection) in the same transaction; the ledger holds a *reference*, not a copy (doc 15).
- **SOURCE_TX_ON_SYNC / OWN_ACCESS_LOG**: offline events appear at synchronization time; audit-service self-events go to its own tables.

## Per-action allowlists (before/after/metadata keys)
Defined per catalog row at BATCH-12; examples: `ROLE_CHANGED`: before.roles, after.roles; `DEVICE_REVOKED`: before.status, after.status; `ADMISSION_*`: after.outcome, after.entry_no, metadata.record_id, metadata.request_fingerprint_prefix (first 8 hex only), never the QR payload or API key.

## Delta BATCH-09 (TL-approved, 2026-12-17) — payload allowlist, không thêm action
`RESERVATION_CREATED` và `RESERVATION_EXPIRED_OR_CANCELLED` có thêm khóa metadata tùy chọn `coupon_id` (UUID coupon; không bao giờ là mã). Catalog (46+ action, outcome, mức bắt buộc) không đổi; sự kiện cũ thiếu khóa vẫn hợp lệ. Nguồn: `backend/audit-contract/src/main/resources/contract/payload-allowlist.json`; test: `ReservationCouponIdContractTest`.
