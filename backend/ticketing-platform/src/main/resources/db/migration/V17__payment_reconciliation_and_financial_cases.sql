-- BATCH-05 / WP05-01: payment integrity, durable reconciliation, refund claims, financial cases.
-- Applied history before this file: V1..V16 (all immutable).
-- Forward-only. Guard-and-fail: abort on incompatible legacy data; never rewrite a historical financial value.
-- No new payment status is introduced (D-02). Derived columns are back-filled from existing evidence only;
-- legacy VNPAY rows are attributed UNKNOWN_LEGACY, never inferred from current configuration (D-08).

DO $guard$
DECLARE n bigint;
BEGIN
  SELECT count(*) INTO n FROM payment_requests WHERE status NOT IN ('PENDING','COMPLETED','FAILED','REFUND_REQUIRED','REFUNDED');
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: unsupported payment status in % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE provider NOT IN ('MOCK','VNPAY','FREE');
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: unsupported payment provider in % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE (provider = 'FREE') <> (amount_cents = 0) OR amount_cents < 0;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: FREE/amount consistency violated by % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE provider = 'VNPAY' AND amount_cents > 999999999999;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: VNPAY amount above 12 digits in % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests
     WHERE provider = 'VNPAY' AND (txn_ref IS NULL OR provider_created_at IS NULL OR pay_expires_at IS NULL);
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: VNPAY rows without provider identity: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE status <> 'PENDING' AND completed_at IS NULL;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: settled payments without completed_at: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE status = 'PENDING' AND completed_at IS NOT NULL;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: PENDING payments with completed_at: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE status = 'REFUNDED' AND (refunded_at IS NULL OR provider <> 'VNPAY');
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: REFUNDED payments that are not confirmed VNPAY refunds: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests
     WHERE refund_request_id IS NOT NULL AND (provider <> 'VNPAY' OR status NOT IN ('COMPLETED','REFUND_REQUIRED','REFUNDED'));
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: refund request on an ineligible payment: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM payment_requests WHERE refund_rejected AND refund_request_id IS NULL;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: refund_rejected without refund_request_id: % row(s)', n; END IF;
  SELECT count(*) INTO n FROM (SELECT refund_request_id FROM payment_requests WHERE refund_request_id IS NOT NULL
                               GROUP BY refund_request_id HAVING count(*) > 1) d;
  IF n > 0 THEN RAISE EXCEPTION 'V17 guard: duplicate refund_request_id values: % value(s)', n; END IF;
END
$guard$;

-- ---- new columns (derived, back-filled from existing evidence only) -------------------------------------
ALTER TABLE payment_requests
  ADD COLUMN provider_environment      VARCHAR(24),
  ADD COLUMN reconciliation_state      VARCHAR(16),
  ADD COLUMN next_query_at             TIMESTAMPTZ,
  ADD COLUMN last_query_at             TIMESTAMPTZ,
  ADD COLUMN unresolved_since          TIMESTAMPTZ,
  ADD COLUMN claim_expires_at          TIMESTAMPTZ,
  ADD COLUMN claimed_by                VARCHAR(96),
  ADD COLUMN query_attempts            INT NOT NULL DEFAULT 0,
  ADD COLUMN last_query_outcome        VARCHAR(32),
  ADD COLUMN refund_state              VARCHAR(16),
  ADD COLUMN refund_kind               VARCHAR(32),
  ADD COLUMN refund_reason             VARCHAR(500),
  ADD COLUMN refund_requested_by       VARCHAR(255),
  ADD COLUMN refund_submit_started_at  TIMESTAMPTZ,
  ADD COLUMN refund_last_attempt_at    TIMESTAMPTZ,
  ADD COLUMN refund_last_response_code VARCHAR(8);

UPDATE payment_requests SET
  provider_environment = CASE provider WHEN 'MOCK' THEN 'MOCK_SIMULATED' WHEN 'FREE' THEN 'FREE' ELSE 'UNKNOWN_LEGACY' END,
  reconciliation_state = CASE WHEN provider = 'VNPAY' AND status = 'PENDING' THEN 'SCHEDULED' ELSE 'NOT_REQUIRED' END,
  next_query_at        = CASE WHEN provider = 'VNPAY' AND status = 'PENDING' THEN now() END,
  refund_state         = CASE WHEN refund_request_id IS NULL THEN 'NONE'
                              WHEN status = 'REFUNDED' THEN 'CONFIRMED'
                              WHEN refund_rejected THEN 'REJECTED'
                              ELSE 'UNCONFIRMED' END;

ALTER TABLE payment_requests
  ALTER COLUMN provider_environment SET NOT NULL,
  ALTER COLUMN reconciliation_state SET NOT NULL,
  ALTER COLUMN refund_state SET NOT NULL,
  ALTER COLUMN reconciliation_state SET DEFAULT 'NOT_REQUIRED',
  ALTER COLUMN refund_state SET DEFAULT 'NONE';

-- ---- validated constraints (no NOT VALID: the guard above proves no legacy violator exists) -------------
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
  ADD CONSTRAINT chk_pr_refund_rejected CHECK (NOT refund_rejected OR refund_request_id IS NOT NULL),
  ADD CONSTRAINT chk_pr_environment CHECK (provider_environment IN
        ('MOCK_SIMULATED','FREE','VNPAY_SANDBOX','VNPAY_PRODUCTION','UNKNOWN_LEGACY')),
  ADD CONSTRAINT chk_pr_reconciliation_state CHECK (reconciliation_state IN
        ('NOT_REQUIRED','SCHEDULED','CLAIMED','UNRESOLVED','RESOLVED')),
  ADD CONSTRAINT chk_pr_refund_state CHECK (refund_state IN
        ('NONE','CLAIMED','SUBMITTING','UNCONFIRMED','CONFIRMED','REJECTED')),
  ADD CONSTRAINT chk_pr_refund_state_request CHECK ((refund_state = 'NONE') = (refund_request_id IS NULL)),
  ADD CONSTRAINT chk_pr_claim CHECK (reconciliation_state <> 'CLAIMED' OR (claimed_by IS NOT NULL AND claim_expires_at IS NOT NULL)),
  ADD CONSTRAINT chk_pr_query_attempts CHECK (query_attempts >= 0);

CREATE UNIQUE INDEX uq_pr_refund_request_id ON payment_requests (refund_request_id) WHERE refund_request_id IS NOT NULL;
CREATE INDEX idx_pr_recon_due ON payment_requests (next_query_at)
  WHERE provider = 'VNPAY' AND reconciliation_state IN ('SCHEDULED','UNRESOLVED');
CREATE INDEX idx_pr_claim_expiry ON payment_requests (claim_expires_at) WHERE reconciliation_state = 'CLAIMED';
CREATE INDEX idx_pr_refund_active ON payment_requests (refund_state) WHERE refund_state IN ('CLAIMED','SUBMITTING','UNCONFIRMED');
CREATE INDEX idx_pr_env_status ON payment_requests (provider_environment, status);

-- Defence in depth for FUTURE updates only: illegal status transitions and environment rewrites are refused.
CREATE FUNCTION payment_requests_guard() RETURNS trigger AS $fn$
BEGIN
  IF NEW.status IS DISTINCT FROM OLD.status AND NOT (
       (OLD.status = 'PENDING'         AND NEW.status IN ('COMPLETED','FAILED','REFUND_REQUIRED'))
    OR (OLD.status = 'COMPLETED'       AND NEW.status IN ('REFUND_REQUIRED','REFUNDED'))
    OR (OLD.status = 'FAILED'          AND NEW.status = 'REFUND_REQUIRED')
    OR (OLD.status = 'REFUND_REQUIRED' AND NEW.status = 'REFUNDED')) THEN
    RAISE EXCEPTION 'illegal payment status transition % -> %', OLD.status, NEW.status;
  END IF;
  IF NEW.provider_environment IS DISTINCT FROM OLD.provider_environment AND OLD.provider_environment <> 'UNKNOWN_LEGACY' THEN
    RAISE EXCEPTION 'provider_environment is immutable once attributed';
  END IF;
  RETURN NEW;
END
$fn$ LANGUAGE plpgsql;
CREATE TRIGGER trg_payment_requests_guard BEFORE UPDATE ON payment_requests
  FOR EACH ROW EXECUTE FUNCTION payment_requests_guard();

-- ---- financial cases and append-only dispositions ---------------------------------------------------------
CREATE TABLE payment_financial_cases (
  case_id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  payment_request_id  UUID NOT NULL REFERENCES payment_requests (payment_request_id),
  reservation_id      UUID NOT NULL,
  case_type           VARCHAR(40) NOT NULL CHECK (case_type IN ('UNRESOLVED_COLLECTION','POSSIBLE_CAPTURE_AMBIGUOUS',
      'AMOUNT_MISMATCH_CAPTURED','REFUND_REQUIRED_OBLIGATION','CAPTURE_ON_CANCELLED_EVENT_ISSUED','REFUND_REJECTED',
      'REFUND_UNCONFIRMED','PROVIDER_EVENT_ANOMALY')),
  dedup_key           VARCHAR(128) NOT NULL DEFAULT '-',
  severity            VARCHAR(8) NOT NULL CHECK (severity IN ('MEDIUM','HIGH')),
  state               VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','ACKNOWLEDGED','ACTION_RECORDED','CLOSED')),
  provider_environment VARCHAR(24) NOT NULL,
  opened_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  ack_due_at          TIMESTAMPTZ NOT NULL,
  action_due_at       TIMESTAMPTZ NOT NULL,
  acknowledged_at     TIMESTAMPTZ,
  acknowledged_by     VARCHAR(255),
  closed_at           TIMESTAMPTZ,
  close_reason        VARCHAR(40) CHECK (close_reason IN ('PROVIDER_CONFIRMED','PROVIDER_RESOLVED_NO_CAPTURE',
      'NON_FINANCIAL_MOCK','MANUALLY_RECONCILED','SUPERSEDED_BY_SYSTEM')),
  summary             VARCHAR(500) NOT NULL,
  CONSTRAINT chk_pfc_closed CHECK ((state = 'CLOSED') = (closed_at IS NOT NULL AND close_reason IS NOT NULL))
);
CREATE UNIQUE INDEX uq_pfc_open_dedup ON payment_financial_cases (payment_request_id, case_type, dedup_key) WHERE state <> 'CLOSED';
CREATE INDEX idx_pfc_queue ON payment_financial_cases (state, severity, ack_due_at) WHERE state <> 'CLOSED';
CREATE INDEX idx_pfc_payment ON payment_financial_cases (payment_request_id);

CREATE TABLE payment_dispositions (
  disposition_id     BIGSERIAL PRIMARY KEY,
  case_id            UUID NOT NULL REFERENCES payment_financial_cases (case_id),
  action             VARCHAR(40) NOT NULL CHECK (action IN ('SYSTEM_OPENED','ACKNOWLEDGE','RECORD_ACTION','REQUEST_REFUND',
      'RECHECK_PROVIDER','AUTHORIZE_REFUND_RESUBMISSION','NON_FINANCIAL_CLOSE','EXTERNAL_REFUND_RECORDED','SYSTEM_CLOSED')),
  actor              VARCHAR(255) NOT NULL,
  actor_role         VARCHAR(16) NOT NULL,
  occurred_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  reason             VARCHAR(1000),
  evidence_type      VARCHAR(40),
  evidence_reference VARCHAR(500),
  previous_state     VARCHAR(16) NOT NULL,
  new_state          VARCHAR(16) NOT NULL
);
CREATE INDEX idx_pd_case ON payment_dispositions (case_id, occurred_at);
CREATE FUNCTION payment_dispositions_append_only() RETURNS trigger AS $fn$
BEGIN
  RAISE EXCEPTION 'payment_dispositions is append-only';
END
$fn$ LANGUAGE plpgsql;
CREATE TRIGGER trg_payment_dispositions_append_only BEFORE UPDATE OR DELETE ON payment_dispositions
  FOR EACH ROW EXECUTE FUNCTION payment_dispositions_append_only();

-- ---- sanitized provider observations (no raw payloads, no secrets, no signatures) -------------------------
CREATE TABLE payment_provider_events (
  event_id                    BIGSERIAL PRIMARY KEY,
  payment_request_id          UUID NOT NULL REFERENCES payment_requests (payment_request_id),
  direction                   VARCHAR(24) NOT NULL CHECK (direction IN ('INBOUND_IPN','OUTBOUND_QUERY','OUTBOUND_REFUND','OUTBOUND_REFUND_QUERY')),
  classification              VARCHAR(32) NOT NULL,
  provider_response_code      VARCHAR(8),
  provider_transaction_status VARCHAR(8),
  provider_txn_no             VARCHAR(64),
  provider_transaction_type   VARCHAR(4),
  amount_cents                BIGINT,
  tmn_code_match              BOOLEAN NOT NULL,
  signature_verified          BOOLEAN NOT NULL,
  occurred_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
  fingerprint                 CHAR(64) NOT NULL,
  CONSTRAINT uq_ppe_identity UNIQUE (payment_request_id, direction, fingerprint)
);
CREATE INDEX idx_ppe_payment ON payment_provider_events (payment_request_id, occurred_at);
