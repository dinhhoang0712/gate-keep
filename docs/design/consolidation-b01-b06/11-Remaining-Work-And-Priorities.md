# 11 - Remaining Work and Priorities

Every open item from `findings.csv` (21), `cross-batch-obligations.csv` (24) and the B05 worklist (179) is placed in one of groups A-I. Nothing here is implemented. No accepted batch is reopened wholesale.

## 1. Classification

### A. Immediate release-scope correction (small, before B09 starts)
| Id | Item | Effort | Needs TL |
|---|---|---|---|
| XC-01 | approve CR-SCOPE-002; issue BA delta (no in-place BA edit) | doc | D-01 |
| XC-02 / F-01 | gate `vnpay/sync` on the recovery switch (or run release with `vnpay.enabled=false`); add negative IT; align web `PaymentResult.jsx` and mobile auto-sync | small code + 1 IT | D-02 |
| XC-03 / F-02 | `.env.example` `ALLOW_FORCE_OUTCOME=false`; release-profile guard so force-outcome cannot start outside an explicit dev/QA profile; update `docs/setup.md` | config + doc | D-03 |
| XC-04 / F-03 | decide MOCK success-rate for demos | config | D-04 |
| F-05 | documented exception for AC-PAY-06-04/06-06 on the historical payment | doc | D-06 |
| F-19 | BA text deltas listed in `04-BA-Impact-Analysis.md` | doc | D-01 |
| F-09, F-08 | unit wording; dangling `docs/design/zalopay` reference | doc | no |

### B. Existing B07 responsibility
Gate refuses scans while a refund claim is active (XB-B07-01) and for CANCELLED events (XB-B07-02); duplicate detection and entry-number uniqueness (V19, untracked); signed-QR verification tamper/expiry (CT-11); audit trail (AC-CHK-08); **F-10**: list every accepted test the working tree modified (`Batch06LifecycleIT` outcome change TICKET_VOIDED -> EVENT_CANCELLED) and show the old-QR and void invariants survive; keep test isolation from Development Kafka/DB. This review does not evaluate B07 code.

### C. Existing B08 responsibility
Offline queue and synchronization; D-15 per-device watermark; revocation = unknown until sync (XB-B08-01/02); offline tests; clock-skew cases (needs D-10).

### D. B09/B10/B11 business responsibility
B09/B10: regression of XB-16/XB-18, FREE-via-coupon, PD-16 allocation, waitlist -> reservation -> MOCK payment, SUP-IV-*. **B11: dashboard revenue semantics (F-04/D-05) must be decided before B11 design freeze**; TC-ND-05; CSV provider column labelling.

### E. B12 data integrity responsibility
Anomaly reconciliation XC-13 (274/52/8, 346 vs 350 on live DB); QR retention XC-14; alert for unissued tickets > 5 min (F-12); OSIV audit XC-21.

### F. B13 frontend responsibility
MOCK notice text ("Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật.", as approved in SCR-05-01); mobile checkout parity and capability-driven method list; remove/hide VNPay result-page entry for new payments; cancellation/refund wording for MOCK/FREE (XC-23); admin banner for historical PENDING; the 10 isolated live specs (XC-17).

### G. B14 security and reliability responsibility
Distributed rate limiting; route-policy matrix incl. payment/admin routes (SUP-AU-06); configuration hardening and Compose pass-through policy (F-13); `refund-enabled` surfaced through capabilities (F-16).

### H. B15/B16 verification responsibility
Execute `remaining-assertion-worklist.csv` (179; P1 79); close FR-PAY-09/WP-08B (F-15); load test CT-13; clock-skew and offline tests; isolated live regression; live checkpoint for the protected payment and exposure checks (D-07); production-source fingerprints in manifests (F-21); TL decision records (F-06).

### I. External integration excluded from the current release
SUP-SX-01..09, DWP-EXT-PAY (G5-A..D), MoMo/ZaloPay/Stripe, tunnel/IPN proxy, truststore, provider refund interoperability. Keep DEFERRED_EXTERNAL; never PASS.

## 2. Priority order

Priority is driven by the APP-07 assignment first, then by financial safety.

| Rank | Work | Why now |
|---|---|---|
| 1 | CR-SCOPE-002 decisions D-01..D-06 (this gate) | unblocks B09 and defines the release |
| 2 | F-01 and F-02 corrections | closes the only P1 exposure items; small |
| 3 | **B07 acceptance** (check-in, duplicate detection, QR verification, audit) | core assignment item with no accepted evidence |
| 4 | **B08** offline queue + clock-skew + D-15 | core assignment item; only after B07 |
| 5 | B11 dashboard with revenue decision D-05 | core assignment item |
| 6 | P1 slice of the B05 worklist (79 TC), run alongside B07/B08 test cycles | financial safety must not wait for the end |
| 7 | B12 reconciliation and alerts | integrity hygiene before release candidate |
| 8 | B13 UI text, mobile parity; B09/B10 regression | product quality |
| 9 | B14 hardening | security closure |
| 10 | B15/B16 full regression, load test, live checkpoint | final evidence |

## 3. How the MOCK-only decision changes effort

Removes from the critical path: VNPay Sandbox gates (9 TC), tunnel operations, merchant approval, refund interoperability (D-15 final rule), 10 external-only TC (<=10 of 179). Does **not** reduce: 153 required TC (33 + 62 + 39 + 19), 79 P1 financial/security invariants, the F-01/F-02 corrections, or the need to prove the historical payment stays untouched.

## 4. Does any accepted batch genuinely require reopening?

| Batch | Demonstrated material defect? | Verdict |
|---|---|---|
| B01 | none; text delta only | delta via CR-SCOPE-002, no reopen |
| B02 | none | no |
| B03 | none | no |
| B04 | none | no |
| B05 | F-01 (P1 behaviour gap), F-02 (P1 config guard), QA evidence debt | **targeted correction only** (two small items + evidence work); the batch's design and acceptance stand |
| B06 | none (TC-ND-05, TC-TKT-08-S1 are approved deferrals) | no |

"Reopen" would mean re-running design and acceptance. That is not justified: no accepted behaviour is shown wrong, only missing evidence (B05) and one unguarded path (F-01). Handle F-01/F-02 as change requests inside B05's module, not as a batch reopening, and record them in B05's acceptance register.
