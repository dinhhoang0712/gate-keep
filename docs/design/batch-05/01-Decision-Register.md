# BATCH-05 — Decision register (D-01..D-14) and open items

Technical Lead decisions from the Preliminary Audit review; the 'summary' column is the design interpretation used in this phase. Open items need an explicit decision or Project Owner action before the stated work package starts. Source of truth for tooling: `docs/qa/batch-05/decision-register.json`.

| ID | Title | Status | Design interpretation |
|---|---|---|---|
| D-01 | Uncertain provider outcomes never settle FAILED | APPROVED | Only authoritative definitive failure evidence may settle FAILED/release inventory. Expiry, timeout, NOT_FOUND, PENDING, missing callback, signature failure and ambiguous responses stay protected and unresolved with durable alerts. No NOT_FOUND exception (provider semantics unverified). Codes 04 and 07 are conservative-unresolved. |
| D-02 | State model separation | APPROVED | Payment statuses unchanged (5). Separate reconciliation_state, refund_state and financial-case state as columns/tables; no new payment status. |
| D-03 | Financial cases and dispositions | APPROVED_WITH_REVISION | payment_financial_cases + append-only payment_dispositions. Deduplication by (payment, case_type, dedup_key) among non-closed cases, not one-case-per-payment. Real VNPay obligations close only on provider-confirmed evidence; ADMIN notes never close them. |
| D-04 | Provider event history | APPROVED | payment_provider_events: sanitized metadata + fingerprint; event identity defined by provider-supplied identifiers, not by txnRef alone. |
| D-05 | MOCK/FREE obligations | APPROVED | Canonical BA overrides handoff wording: no fictitious refunds; MOCK REFUND_REQUIRED may receive an audited non-financial disposition; never set REFUNDED. |
| D-06 | Refund eligibility and safe execution | APPROVED_WITH_REQUIRED_SAFETY | Eligibility validated before any provider command; durable claim before external call; provider call outside locks; ambiguous outcome preserves the claim and reconciles; never a new request id blindly. |
| D-07 | Durable reconciliation | APPROVED | Persisted schedule/claim fields; 60 s start, 5 min alert, fast first 30 min, ~60 min until 24 h, follow-up queue after; SKIP LOCKED claiming; crash recovery; no reliance on JVM synchronized. |
| D-08 | Provider environment | APPROVED | Explicit provider_environment attribution; legacy VNPAY rows are UNKNOWN_LEGACY, never inferred from current settings. |
| D-09 | Lock hierarchy preserved | APPROVED | No replacement architecture. Transitive G acquisition verified (lockShared). No universal deadlock-freedom claim. |
| D-10 | Issued-ticket event-cancellation obligations | APPROVED (scope split) | BATCH-05 owns case detection and durable obligation; BATCH-06 owns lifecycle/lineage; COMPLETED is not blindly reclassified. |
| D-11 | Payment methods | APPROVED_FOR_DESIGN | Bounded provider registry inside the Payment module; server-controlled capabilities; initiation flag separate from recovery/lookup. |
| D-12 | Buyer lookup provider-independent | APPROVED_FOR_DESIGN | Fix F-16; owner authorization and Current Authority preserved; no ADMIN bypass. |
| D-13 | Admin financial APIs | APPROVED_FOR_DESIGN | List/search/pagination, detail, case queue, acknowledge, dispositions; no arbitrary state mutation. |
| D-14 | Monetary limits (XB-11) | APPROVED_FOR_DESIGN | Provider-specific eligibility using documented 12-digit vnp_Amount; internal 1/100 VND unchanged; checked arithmetic; no rounding. |
| D-15 | Voluntary refund eligibility with offline admission | DECIDED (Technical Lead, final) | The 15-minute idle rule is rejected as an eligibility criterion; usage is not established once admission has opened and any event-scoped designated device exists (BRule-012); device revocation, inactive status, window end and elapsed time are NOT proof that offline scans were synchronised; further correction is a blocker before G5-C; 15 minutes remains an operational warning only. No BATCH-08 lifecycle. |

## Open items

| ID | Item | Owner |
|---|---|---|
| OI-01 | Definitive-failure allowlist for VNPay codes (proposed in 02-State-Machine) needs TL approval and Level 3 observation | TL |
| OI-02 | Anchor for the canonical '5 minutes unresolved' alert (proposed: uncertainty_since, not creation time) | TL |
| OI-03 | Automatic refund submission for captured-but-unfulfilled (PD-03 'no bulk refund commands' vs existing executor): proposed default OFF behind a flag, ADMIN-triggered | TL |
| OI-04 | Polling cadence after 24 h (canonical silent): proposed every 6 h, bounded | TL |
| OI-05 | querydr/refund checksum algorithm is not defined on any page read (hashWithSecureType); current HMAC-SHA512 pipe scheme is unverified until Level 3 | PO+QA |
| OI-06 | Merchant IPN URL and registered Return URL not verifiable offline; configured return path/origin look inconsistent (see 08) | PO |
| OI-07 | Admin 'manual external refund' evidence flow: how a refund executed outside the system closes a case when querydr cannot prove it | TL |
| OI-08 | Whether merchant has querydr/refund enabled and IP-whitelisted for Sandbox | PO |

No open item is self-approved. Items OI-01..OI-04 and OI-07 require Technical Lead decisions; OI-05, OI-06 and OI-08 need Project Owner/Sandbox evidence and cannot be settled offline.
