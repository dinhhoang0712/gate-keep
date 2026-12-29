# WP12-11 — Audit coverage inventory and executed verification

Status: BATCH-12B checkpoint. Evidence level: every "observed" claim below comes from `(action|outcome)` pairs written by **executed**
integration tests (`target/audit-coverage-observed.txt`, produced by `@AfterEach`/`@AfterAll` hooks in `IdentityAuditIntegrationIT`,
`Wp1205AuditIT`, `AuditQueryApiIT`). Event names that merely appear in test sources are not counted.

## 1. Result

| Measure | Value |
|---|---|
| Catalog `(action, outcome)` pairs (`audit-event-catalog.csv`) | 99 |
| Pairs observed in executed tests | **77** |
| Pairs observed that are *not* in the catalog | 0 |
| Pairs not observed | 22 (all explained in §4) |

Before this checkpoint 67 were observed. Ten pairs were closed by new tests (identity 28 → 31 tests, ticketing `Wp1205AuditIT` 18 → 20):
ACCOUNT_STATUS_CHANGED SUCCESS/DENIED, ROLE_CHANGED FAILURE, PASSWORD_RESET_COMPLETED SUCCESS, EMAIL_VERIFIED SUCCESS,
PASSWORD_RESET_REQUESTED SUCCESS, EVENT_UPDATED SUCCESS, EVENT_PUBLISHED DENIED, EVENT_CANCELLED DENIED, TICKET_TRANSFERRED DENIED.
The new tests also assert no token, password or e-mail appears in the stored envelope.

## 2. Inventory of mechanisms (actual code)

| Mechanism | Where | Classification / decision |
|---|---|---|
| Source ledger writers | `IdentityAuditRecorder`, `JdbcAuditRecorder` (+ `recordHistorical`) | Authoritative capture. Same-transaction (`record`) or durable-own-transaction (`recordDurably`) for refusals. Append-only triggers on `audit_source_event`. |
| Relay | `AuditRelay*` in both services | Transport only; backlog gauge fixed (WP12-09). |
| Central ingestion | audit-service `ingest` | Verifies schema, allow-list, fingerprint; stores `origin` LIVE/IMPORTED (defect fixed, §5). |
| Query / export / replay / review | audit-service `query`, `security` | Self-audited; package cycle query↔security removed. |
| Legacy writer `admin_user_audit` | `AdminUserApplicationService.appendAudit` | Redundant with `ROLE_CHANGED`/`ACCOUNT_STATUS_CHANGED`. No reader in code. Switchable (`AUDIT_LEGACY_ADMIN_USER_AUDIT_ENABLED`); removal deferred to after cutover verification (see WP12-13). |
| Legacy writer `security_event` | `AccountLockoutRecorder.appendSecurityEvent` | Redundant with `ACCOUNT_LOCKED`/`ADMIN_PASSWORD_THROTTLED`. No reader in code. Switchable. |
| `checkin_records`, `payment_dispositions`, `payment_provider_events`, `financial_cases`, `voided_tickets`, domain outbox | ticketing | BUSINESS_RECORD / operational dependency. **Retained**; not audit replacements. |
| DB triggers | `payment_dispositions` append-only; `audit_source_event` append-only | Kept. |
| Actor resolution | `AuditActorResolver` | Actor comes from the validated JWT subject/roles; never from e-mail or request body. |
| Refusal capture | `AuditRefusals.around` (controllers), `AccessDeniedAuditor` (filter-level 403) | DENIED recorded outside the business transaction with closed reason codes; never hides the original refusal. |

## 3. Classification of operations

MANDATORY_AUDIT: registration, role/status changes, account lock, admin password throttle, password reset completion, event
create/update/publish/cancel, ticket-type/coupon changes, ticket transfer/void/refund, reservation/payment confirmation (MOCK/FREE),
financial-case open/acknowledge/disposition, device register/revoke, admission outcomes, report export, central review/replay/export.
SUPPLEMENTARY_AUDIT: login, e-mail verification, reset request, image upload, waitlist, resend, device authentication.
BUSINESS_RECORD_ONLY / OPERATIONAL_LOG_ONLY: read-only queries, counters, structured logs (kept as is).
DEFERRED_FEATURE: BATCH-08 offline events (15 pairs), VNPay payment-status transitions.
Action and outcome were reviewed independently: each action's SUCCESS, DENIED and FAILURE rows are listed separately in the matrix
(`docs/qa/centralized-audit/phase11/observed-pairs.txt`).

## 4. The 22 unobserved pairs

| Pairs | Reason | Disposition |
|---|---|---|
| OFFLINE_AUTHORITY_*, CERTIFICATE_*, CLOCK_UNCERTAINTY_OBSERVED, LOCAL_PROVISIONAL_ADMISSION_OBSERVED, SYNC_*, AUTHORITATIVE_ADMISSION_RESULT (15) | BATCH-08 not accepted | DEFERRED_FEATURE; unchanged. |
| PAYMENT_REFUND_REQUESTED SUCCESS and FAILURE (MANDATORY) | Reachable only through the VNPay online-refund path, which is disabled in this release | **Release gate**: must have an executed test before VNPay is enabled. DENIED is covered. |
| LOGIN FAILURE | Code never emits it; failed credentials are recorded as LOGIN DENIED | Catalog row is unused; recommend removing the outcome from the catalog in a future contract revision (contract change → TL). |
| DEVICE_AUTHENTICATED SUCCESS/FAILURE, ADMISSION_IDEMPOTENT_REPLAY SUCCESS | Not emitted by design (high-volume, no state change); only listed in a sensitivity mapping | No action; documented. |
| EVENT_IMAGE_UPLOADED SUCCESS (SUPPLEMENTARY) | Emitted by `EventImageService`; needs object-storage upload, no executed test | Open, low severity. DENIED covered. |

## 5. Defects found and fixed in this checkpoint

1. `AuditEventRepository` always stored `origin=LIVE`, so imported history was indistinguishable; now `IMPORTED` when `metadata.historical_import` is present (test added).
2. audit-service package cycle `query` ↔ `security` (SelfAuditRecorder, problem body); removed and guarded by `ArchitectureConformanceTest`.
3. Backlog gauges could read NaN after GC (`strongReference(true)`), regression tests added in both services.
4. `ADMISSION_REJECTED` for refused scans from a registered device had no executed assertion; added.
5. Ten coverage gaps listed in §1.

## 6. Residual risks

- VNPay status transitions (`OnlinePaymentApplicationService`) write no audit; VNPay stays disabled. Gate in WP12-13.
- Admin role/status change rolls back if the audit insert fails (AE-ADM-001): intentional, in the risk register.
- Coverage is "executed in these three suites"; other suites were not instrumented and are not credited.

## 7. Catalog closure (BATCH-12B, TL ruling 4)

Reviewed against the approved design (`07-Audit-Event-Catalog.md`, `phase05-wp1204-final-closure-report-vi.md`, WP12-05 report). **No catalog row was removed
and no mandatory coverage was reduced.** The shared catalog and its golden copy are unchanged.

| Pair | Approved semantics | Conclusion |
|---|---|---|
| LOGIN FAILURE | WP12-04 closure (accepted by the TL) records wrong credentials, locked, throttled and unknown account as **DENIED** with closed reason codes. FAILURE means a technical fault while logging in; an audit-write fault fails the request atomically instead of producing a second event. | Row stays (reserved for technical faults); intentionally not emitted; SUPPLEMENTARY. A catalog revision would be a contract change and is not needed. |
| DEVICE_AUTHENTICATED SUCCESS/FAILURE | AE-DEV-003 `DERIVED_FROM_RECORD`: evidence is the `checkin_records` row (DEVICE_NOT_FOUND/DEVICE_REVOKED), which is audited as ADMISSION_REJECTED_UNAUTHENTICATED / ADMISSION_REJECTED. | Intentionally not emitted separately (would duplicate the admission event). Covered through the admission outcomes. |
| ADMISSION_IDEMPOTENT_REPLAY SUCCESS | AE-ADM-004: an exact replay adds no record (FR-CHK-08), so there is no new evidence. | Intentionally not emitted; `admissionOutcomesReplayAndConflictAreAuditedExactlyOnce` asserts a replay adds no event. |
| EVENT_IMAGE_UPLOADED SUCCESS | emitted by `EventImageService` after the image is READY | **Now covered**: `EventImageStorageIT.aSuccessfulUploadIsAuditedAsEventImageUploadedWithoutTheFilenameOrContent` against the real RustFS container (existing test infrastructure, no new dependency): 11/11. |
| 15 offline pairs | BATCH-08 | Deferred, unchanged; BATCH-08 code is excluded from the acceptance tree. |
| PAYMENT_REFUND_REQUESTED SUCCESS/FAILURE | VNPay online refund only | Disabled and release-gated: VNPay stays off until these pairs have executed tests. |

Observed pairs: 77 of 99 recorded by the instrumented suites in the clean acceptance run (`phase12/observed-pairs-acceptance.txt`) plus EVENT_IMAGE_UPLOADED SUCCESS asserted directly in `EventImageStorageIT` (that suite has no recording hook) = 78. The 21 not observed are exactly: 15 offline, 2 refund (VNPay gate), LOGIN FAILURE, DEVICE_AUTHENTICATED ×2, ADMISSION_IDEMPOTENT_REPLAY.
