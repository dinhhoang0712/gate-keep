# BATCH-05 — V17 migration design (guard-and-fail, forward-only)

Status: design. **No SQL was executed against any database.** The SQL below is a sketch for review, not a file to apply. Verified preconditions: migrations present are V1..V16; V17 is free. V1..V16 are never edited (V16 checksum is recorded in the main database's Flyway history).

Proposed file: `backend/ticketing-platform/src/main/resources/db/migration/V17__payment_reconciliation_and_financial_cases.sql`.
Pattern: identical to V16 — guard-and-fail first (abort, change nothing, no history row), then fully validated constraints (no `NOT VALID`), then additive structures. No historical financial value is rewritten.

## 1. Domain semantics the constraints must respect (from source, V3/V6/V9/V13 and the dataset facts)
- `status`: PENDING, COMPLETED, FAILED, REFUND_REQUIRED, REFUNDED (`PaymentStatus`).
- `provider`: MOCK (default for pre-V6 rows), VNPAY, FREE. FREE rows have `amount_cents=0`; every other row has `amount_cents>0` (V9 relaxed `>0` to `>=0` only for FREE).
- MOCK/FREE rows are terminal at creation (`completed_at` set); VNPAY rows start PENDING with `txn_ref`, `provider_created_at`, `pay_expires_at`.
- `completed_at` is set for COMPLETED, FAILED, and kept for REFUND_REQUIRED/REFUNDED; NULL for PENDING.
- Refund columns (V13) only apply to VNPAY.
- Legacy: REFUNDED rows may predate `refund_request_id` (V13 added it later), so REFUNDED must **not** require a refund request id.
- Baseline dataset (reported, to be re-verified by the preflight): 121 MOCK COMPLETED, 23 FREE COMPLETED, 13 MOCK FAILED, 0 PENDING, no VNPAY rows. These counts are expected to satisfy every constraint below; that is a prediction, not a result.

## 2. Guard-and-fail preflight (DO block, raises with counts; zero rows are touched)
Each condition raises `EXCEPTION 'V17 guard: <rule> violated by % row(s)'` when its count is non-zero:
1. `status NOT IN ('PENDING','COMPLETED','FAILED','REFUND_REQUIRED','REFUNDED')`
2. `provider NOT IN ('MOCK','VNPAY','FREE')`
3. `(provider='FREE') <> (amount_cents = 0)`
4. `provider='VNPAY' AND amount_cents > 999999999999`
5. `provider='VNPAY' AND (txn_ref IS NULL OR provider_created_at IS NULL OR pay_expires_at IS NULL)`
6. `status IN ('COMPLETED','FAILED','REFUND_REQUIRED','REFUNDED') AND completed_at IS NULL`
7. `status='PENDING' AND completed_at IS NOT NULL`
8. `status='REFUNDED' AND (refunded_at IS NULL OR provider <> 'VNPAY')` (MOCK is never REFUNDED, D-05)
9. `refund_request_id IS NOT NULL AND (provider <> 'VNPAY' OR status NOT IN ('COMPLETED','REFUND_REQUIRED','REFUNDED'))`
10. `refund_rejected AND refund_request_id IS NULL`
11. duplicate non-null `refund_request_id`
A violation means **stop and write a remediation plan with the Technical Lead**; the migration never repairs rows by itself.

## 3. Validated constraints and indexes
```sql
ALTER TABLE payment_requests
  ADD CONSTRAINT chk_pr_status   CHECK (status   IN ('PENDING','COMPLETED','FAILED','REFUND_REQUIRED','REFUNDED')),
  ADD CONSTRAINT chk_pr_provider CHECK (provider IN ('MOCK','VNPAY','FREE')),
  ADD CONSTRAINT chk_pr_amount_by_provider CHECK (
        (provider = 'FREE' AND amount_cents = 0) OR (provider <> 'FREE' AND amount_cents > 0)),
  ADD CONSTRAINT chk_pr_vnpay_amount_max CHECK (provider <> 'VNPAY' OR amount_cents <= 999999999999),
  ADD CONSTRAINT chk_pr_vnpay_identity CHECK (provider <> 'VNPAY'
        OR (txn_ref IS NOT NULL AND provider_created_at IS NOT NULL AND pay_expires_at IS NOT NULL)),
  ADD CONSTRAINT chk_pr_completed_at CHECK (
        (status = 'PENDING' AND completed_at IS NULL) OR (status <> 'PENDING' AND completed_at IS NOT NULL)),
  ADD CONSTRAINT chk_pr_refunded CHECK (status <> 'REFUNDED' OR (refunded_at IS NOT NULL AND provider = 'VNPAY')),
  ADD CONSTRAINT chk_pr_refund_scope CHECK (refund_request_id IS NULL
        OR (provider = 'VNPAY' AND status IN ('COMPLETED','REFUND_REQUIRED','REFUNDED'))),
  ADD CONSTRAINT chk_pr_refund_rejected CHECK (NOT refund_rejected OR refund_request_id IS NOT NULL);
CREATE UNIQUE INDEX uq_pr_refund_request_id ON payment_requests (refund_request_id) WHERE refund_request_id IS NOT NULL;
```
Scoped uniqueness: `refund_request_id` is unique among rows that have one; MOCK/FREE rows never carry one.
Status-transition guard (defence in depth, illegal pairs from `02` section 1): `BEFORE UPDATE OF status` trigger `trg_pr_status_transition` raising on any pair not in the allowed set. It only judges *future* updates, so no historical row is touched.

## 4. New columns on `payment_requests` (all nullable or defaulted; derived backfill only)
| Column | Type | Default / backfill |
|---|---|---|
| `provider_environment` | VARCHAR(24) NOT NULL | MOCK -> `MOCK_SIMULATED`, FREE -> `FREE`, VNPAY -> `UNKNOWN_LEGACY` (**never** inferred from current configuration, D-08); CHECK IN (`MOCK_SIMULATED`,`FREE`,`VNPAY_SANDBOX`,`VNPAY_PRODUCTION`,`UNKNOWN_LEGACY`); trigger forbids changes except from `UNKNOWN_LEGACY` |
| `reconciliation_state` | VARCHAR(16) NOT NULL | PENDING VNPAY -> `SCHEDULED`; others `NOT_REQUIRED`; CHECK IN (5 values) |
| `next_query_at`, `last_query_at`, `unresolved_since`, `claim_expires_at` | TIMESTAMPTZ | NULL; for existing PENDING VNPAY rows `next_query_at = now()` |
| `query_attempts` | INT NOT NULL | 0; CHECK >= 0 |
| `last_query_outcome`, `claimed_by` | VARCHAR(32 / 96) | NULL |
| `refund_state` | VARCHAR(16) NOT NULL | derived: no request id -> `NONE`; REFUNDED -> `CONFIRMED`; `refund_rejected` -> `REJECTED`; request id present otherwise -> `UNCONFIRMED` (conservative, lookup-only); CHECK IN (6 values) |
| `refund_kind`, `refund_reason`, `refund_requested_by` | VARCHAR | NULL (legacy claims keep NULL) |
| `refund_submit_started_at`, `refund_last_attempt_at` | TIMESTAMPTZ | NULL |
| `refund_last_response_code` | VARCHAR(8) | NULL |
Consistency checks: `refund_state <> 'NONE' <=> refund_request_id IS NOT NULL`; `reconciliation_state IN ('CLAIMED') -> claimed_by IS NOT NULL AND claim_expires_at IS NOT NULL`.

## 5. New tables
```sql
CREATE TABLE payment_financial_cases (
  case_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  payment_request_id UUID NOT NULL REFERENCES payment_requests(payment_request_id),
  reservation_id UUID NOT NULL,
  case_type VARCHAR(40) NOT NULL CHECK (case_type IN ('UNRESOLVED_COLLECTION','POSSIBLE_CAPTURE_AMBIGUOUS','AMOUNT_MISMATCH_CAPTURED',
      'REFUND_REQUIRED_OBLIGATION','CAPTURE_ON_CANCELLED_EVENT_ISSUED','REFUND_REJECTED','REFUND_UNCONFIRMED','PROVIDER_EVENT_ANOMALY')),
  dedup_key VARCHAR(128) NOT NULL DEFAULT '-',
  severity VARCHAR(8) NOT NULL CHECK (severity IN ('MEDIUM','HIGH')),
  state VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','ACKNOWLEDGED','ACTION_RECORDED','CLOSED')),
  provider_environment VARCHAR(24) NOT NULL,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(), ack_due_at TIMESTAMPTZ NOT NULL, action_due_at TIMESTAMPTZ NOT NULL,
  acknowledged_at TIMESTAMPTZ, acknowledged_by VARCHAR(255),
  closed_at TIMESTAMPTZ, close_reason VARCHAR(40) CHECK (close_reason IN ('PROVIDER_CONFIRMED','PROVIDER_RESOLVED_NO_CAPTURE','NON_FINANCIAL_MOCK','SUPERSEDED_BY_SYSTEM')),
  summary VARCHAR(500) NOT NULL,
  CHECK ((state = 'CLOSED') = (closed_at IS NOT NULL AND close_reason IS NOT NULL)),
  CHECK (ack_due_at = opened_at + interval '24 hours' AND action_due_at = opened_at + interval '48 hours'));
CREATE UNIQUE INDEX uq_pfc_open_dedup ON payment_financial_cases (payment_request_id, case_type, dedup_key) WHERE state <> 'CLOSED';
CREATE INDEX idx_pfc_queue ON payment_financial_cases (state, severity, ack_due_at) WHERE state <> 'CLOSED';
CREATE INDEX idx_pfc_payment ON payment_financial_cases (payment_request_id);

CREATE TABLE payment_dispositions (
  disposition_id BIGSERIAL PRIMARY KEY, case_id UUID NOT NULL REFERENCES payment_financial_cases(case_id),
  action VARCHAR(40) NOT NULL CHECK (action IN ('ACKNOWLEDGE','RECORD_ACTION','REQUEST_REFUND','RECHECK_PROVIDER',
      'AUTHORIZE_REFUND_RESUBMISSION','NON_FINANCIAL_CLOSE','CLOSE_NOTE','SYSTEM_OPENED','SYSTEM_CLOSED')),
  actor VARCHAR(255) NOT NULL, actor_role VARCHAR(16) NOT NULL, occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  reason VARCHAR(1000), evidence_type VARCHAR(40), evidence_reference VARCHAR(500),
  previous_state VARCHAR(16) NOT NULL, new_state VARCHAR(16) NOT NULL);
-- append-only: BEFORE UPDATE OR DELETE trigger raises

CREATE TABLE payment_provider_events (
  event_id BIGSERIAL PRIMARY KEY, payment_request_id UUID NOT NULL REFERENCES payment_requests(payment_request_id),
  direction VARCHAR(24) NOT NULL CHECK (direction IN ('INBOUND_IPN','OUTBOUND_QUERY','OUTBOUND_REFUND','OUTBOUND_REFUND_QUERY')),
  classification VARCHAR(32) NOT NULL, provider_response_code VARCHAR(8), provider_transaction_status VARCHAR(8),
  provider_txn_no VARCHAR(64), provider_transaction_type VARCHAR(4), amount_cents BIGINT,
  tmn_code_match BOOLEAN NOT NULL, signature_verified BOOLEAN NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(), fingerprint CHAR(64) NOT NULL,
  UNIQUE (payment_request_id, direction, fingerprint));
CREATE INDEX idx_ppe_payment ON payment_provider_events (payment_request_id, occurred_at);
```
Recovery indexes on `payment_requests`: `idx_pr_recon_due (next_query_at) WHERE reconciliation_state IN ('SCHEDULED','UNRESOLVED') AND provider='VNPAY'`; `idx_pr_claim_expiry (claim_expires_at) WHERE reconciliation_state='CLAIMED'`; `idx_pr_refund_active (refund_state) WHERE refund_state IN ('CLAIMED','SUBMITTING','UNCONFIRMED')`; `idx_pr_env_status (provider_environment, status)`.
Existing partial indexes (`idx_payment_requests_pending`, `idx_payment_outstanding_refunds`) stay.

## 6. Deliberate non-changes
- No new payment status; no change to `tickets`, `outbox_events`, existing FKs; `reservation_id` stays FK-less (module boundary, as today).
- No data copied from other repositories; no dependency added.
- Money columns unchanged (`amount_cents BIGINT`, 1/100 VND).

## 7. Verification and stages
- **Stage A (isolated, G2):** `MigrationV17GuardIT` (one PostgreSQL 16 container per scenario, pattern of `MigrationV16GuardIT`): one failing case per guard (`SUP-MG-01..05`), consistent legacy-like data migrates with correct derived backfill (`SUP-MG-06`), idempotent re-run and checksum (`SUP-MG-07`), trigger/index checks (`SUP-MG-08`), plus `SUP-ENV-02` (legacy VNPAY -> UNKNOWN_LEGACY).
- **Stage B (G3, separate approval):** read-only SELECT preflight (counts per guard) -> verified backup -> identified application process stopped or compatible -> Flyway V17 -> post-migration read-only reconciliation (row counts unchanged, no status or amount changed). Considers existing Docker volumes: a volume with legacy data fails the guard rather than being silently changed. `docs/postgres-migration.md` is followed for any topology question; no database topology change is proposed.
- Rollback: Flyway is forward-only; the guard makes the migration abort without history row. After a successful migration, a defect is fixed by V18, never by editing V17.
