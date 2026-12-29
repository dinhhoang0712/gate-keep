import csv, json
R = 'D:/Dev/project/reliable-event-ticketing/'
Q = R + 'docs/qa/consolidation-b01-b06/'

def wcsv(name, rows):
    with open(Q + name, 'w', newline='', encoding='utf-8') as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader(); w.writerows(rows)
    print(name, len(rows))

# ------------------------------------------------------------------ batch-status.csv
bs = [
 dict(batch='BATCH-01', scope='Canonical BA baseline v2.1.1', tag='(none - BA baseline, not a batch tag)', tag_commit='n/a',
      recorded_status='DECIDED_FOR_COURSE_SCOPE', recorded_counts='70 FR / 277 AC / 30 BRule / 18 PD / 12 NFR / 16 domains',
      verified_by_consolidation='requirements.json sha256 and 59 hashed docs/ba files match manifest.json; docs/ba has no working-tree change; 277 traceability rows (278 lines incl. header)',
      evidence_location='docs/ba/manifest.json; docs/ba/validation-report.json',
      open_obligations='BA text still describes VNPay as payment mode (BRule-008, PD-12, AC-PAY-01-01, 13-Decision-Tables, 23-State-Transitions) -> CR-SCOPE-002 proposal only',
      reopen_required='NO'),
 dict(batch='BATCH-02', scope='Identity: auth, current authority, lifecycle, audit (13 FR / 60 AC / 77 TC)', tag='batch-02-v1.0', tag_commit='e9d5445',
      recorded_status='ACCEPTED_WITH_DEFERRED_DEPENDENCIES', recorded_counts='TC 76 PASS + 1 DEFERRED; AC 59 PASS + 1 PARTIAL; FR 12 PASS + 1 PARTIAL (FR-PAY-09)',
      verified_by_consolidation='tag annotation and docs/qa/ba-v2.1/remediation/BATCH-02/acceptance-record.md agree; per-TC result file is under output/system-audit, not docs/qa',
      evidence_location='docs/qa/ba-v2.1/remediation/BATCH-02; docs/design/batch-02; docs/qa/batch-02',
      open_obligations='WP-08B / FR-PAY-09 remainder (B05 delivered the admin lookup but 13 FR-PAY-09 TCs have no per-TC evidence); distributed rate limiting -> B14; mobile deferred',
      reopen_required='NO (MOCK-only scope changes no B02 acceptance condition)'),
 dict(batch='BATCH-03', scope='Event and ticket type management, cancellation, RustFS banners (10 FR / 30 AC / 148 TC)', tag='batch-03-v1.0', tag_commit='a58dd33',
      recorded_status='ACCEPTED_WITH_DEFERRED_DEPENDENCIES', recorded_counts='TC 145 PASS + 1 PARTIAL + 2 DEFERRED; AC 27 PASS + 3 PARTIAL; FR 7 PASS + 3 PARTIAL; findings 25 RESOLVED_VERIFIED + 5 DEFERRED_APPROVED',
      verified_by_consolidation='counts recomputed from docs/qa/batch-03/test-execution-results.csv, ac-matrix.csv, fr-matrix.csv, findings-disposition.csv',
      evidence_location='docs/qa/batch-03; docs/design/batch-03',
      open_obligations='TC-CONC-11 (transfer under lock protocol) closed by B06 as SATISFIED_LOCAL; TC-MON-06 owned by B04; TC-EVT-07-03 partial (hold/schedule belongs to B04)',
      reopen_required='NO'),
 dict(batch='BATCH-04', scope='Reservation, inventory, holds, account lock, event gate (29 AC / 280 TC)', tag='batch-04-v1.0', tag_commit='d65ae7b',
      recorded_status='ACCEPTED_WITH_DEFERRED_DEPENDENCIES', recorded_counts='TC 278 PASS + 1 DEFERRED + 1 SUPERSEDED; AC 28 PASS + 1 PASS_WITH_DEFERRED_ASSERTION; 27 findings verified (7 with limitation)',
      verified_by_consolidation='ac-matrix.csv recomputed: 28 PASS + 1 PASS_WITH_DEFERRED_ASSERTION; tag annotation matches',
      evidence_location='docs/qa/batch-04; docs/qa/ba-v2.1/remediation/BATCH-04',
      open_obligations='B05 handoff F04-22/F04-23/F04-26 and XB-16/XB-18 (B05 TCs SUP-IV-*, SUP-PR-* still without per-TC evidence); OSIV audit of new paths -> B12',
      reopen_required='NO'),
 dict(batch='BATCH-05', scope='Payment, reconciliation, financial safety (FR-PAY-01..10, 42 AC, 188 TC)', tag='batch-05-v1.0', tag_commit='d153b08',
      recorded_status='ACCEPTED_WITH_DEFERRED_DEPENDENCIES (MOCK/FREE accepted, external provider deferred); decision text for 2 conditions is a user-message note, not a separate TL document',
      recorded_counts='188 TC = 9 VERIFIED + 25 PARTIAL + 9 DEFERRED_EXTERNAL + 10 DEFERRED_ISOLATED + 4 OPS/MIG not executed + 131 NO_PER_TC_EVIDENCE; no AC claimed PASS',
      verified_by_consolidation='all six counts recomputed from tc-disposition-mock-scope.csv: exact match; dwp-tc-map-outstanding.csv has 179 rows (188-9)',
      evidence_location='docs/qa/batch-05; docs/design/batch-05; no output/system-audit/.../BATCH-05/acceptance-record.md exists',
      open_obligations='179 non-verified TCs (57 financial/security invariants with no per-TC evidence + 22 partial invariants); recovery suspended for historical PENDING VNPay payment; D-15; finding F-01 (sync bypass)',
      reopen_required='NO full reopen; targeted corrections only (see findings F-01, F-02)'),
 dict(batch='BATCH-06', scope='Ticket lifecycle, lineage V18, transfer, void, refund guard, test isolation (8 primary FR + 6 context FR / 140 TC)', tag='batch-06-v1.0', tag_commit='01ad01f',
      recorded_status='ACCEPTED_WITH_DEFERRED_DEPENDENCIES', recorded_counts='TC 138 PASS + 1 DEFERRED (TC-ND-05 -> B11) + 1 GAP (TC-TKT-08-S1 -> B12); backend 803 tests 0 failures; Playwright 17 (11 live, 6 route-mock); assertion matrix 176 PASS / 1 OPEN / 1 DEFERRED of 178',
      verified_by_consolidation='test-execution-results.csv 138/1/1 recomputed; HEAD == local tag target; all 100 recorded test-source fingerprints equal HEAD content; 4 of them differ in the working tree because of B07 edits',
      evidence_location='docs/qa/batch-06; docs/design/batch-06',
      open_obligations='XB-B06-ISO-01 historical anomalies -> B12; D-15 -> B08; XB-B07-01/02 -> B07; XB-B11-01 -> B11; XB-B12-01 -> B12',
      reopen_required='NO'),
]
wcsv('batch-status.csv', bs)

# ------------------------------------------------------------------ requirement-scope-impact.csv
ac = json.load(open(R + 'docs/ba/machine-readable-ac.json', encoding='utf-8'))['acceptance']
ac_by_fr = {}
for a in ac:
    ac_by_fr.setdefault(a['requirement_id'], []).append(a['id'])
req = {r['requirement_id']: r for r in json.load(open(R + 'docs/ba/requirements.json', encoding='utf-8'))['requirements']}

AC_T = {  # treatment per PAY AC
 'AC-PAY-01-01': ('MODIFY_ADD_MOCK_VARIANT', 'Text says "VNPay mode"; add MOCK variant (201 COMPLETED synchronously, amount=snapshot, tickets issued asynchronously); VNPay variant excluded from release acceptance, not deleted'),
 'AC-PAY-01-02': ('RETAIN_REQUIRED_RELEASE', 'provider-agnostic ownership/expiry guard'),
 'AC-PAY-01-03': ('RETAIN_REQUIRED_RELEASE', 'client amount ignored; forceOutcome refused unless deployment allows it'),
 'AC-PAY-01-04': ('RETAIN_REQUIRED_RELEASE', 'verified-email gate (BRule-004)'),
 'AC-PAY-01-05': ('RETAIN_REQUIRED_RELEASE', 'existing obligation recoverable by unverified owner'),
 'AC-PAY-02-01': ('RETAIN_REQUIRED_RELEASE', ''), 'AC-PAY-02-02': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-02-03': ('RETAIN_REQUIRED_RELEASE', 'concurrent first requests -> one payment'), 'AC-PAY-02-04': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-03-01': ('RETAIN_REQUIRED_RELEASE', 'MOCK/FREE/VNPAY(historical) lookup'), 'AC-PAY-03-02': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-03-03': ('RETAIN_REQUIRED_RELEASE', 'paid, ticket issuance in progress (async outbox) - applies to MOCK/FREE'), 'AC-PAY-03-04': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-04-01': ('RETAIN_SIMULATOR_ONLY', 'IPN stays reachable (bean-gated) for the historical record; prove on signed simulator; not a release demo behaviour'),
 'AC-PAY-04-02': ('RETAIN_SIMULATOR_ONLY', 'bad signature/amount must never change state'),
 'AC-PAY-04-03': ('RETAIN_SIMULATOR_ONLY', 'rollback on persistence fault'),
 'AC-PAY-05-01': ('RETAIN_SIMULATOR_ONLY', 'sync/querydr; see finding F-01'), 'AC-PAY-05-02': ('RETAIN_SIMULATOR_ONLY', 'unverified answer never success'),
 'AC-PAY-05-03': ('RETAIN_SIMULATOR_ONLY', ''),
 'AC-PAY-06-01': ('RETAIN_SIMULATOR_ONLY', 'verified success on pending'), 'AC-PAY-06-02': ('RETAIN_HISTORICAL_PROTECTION', 'timeout never releases hold: protects the historical PENDING payment'),
 'AC-PAY-06-03': ('RETAIN_SIMULATOR_ONLY', ''), 'AC-PAY-06-04': ('RETAIN_HISTORICAL_PROTECTION', 'durable alert at 5 min; cannot fire for the historical record while recovery is disabled -> finding F-05'),
 'AC-PAY-06-05': ('RETAIN_SIMULATOR_ONLY', ''), 'AC-PAY-06-06': ('RETAIN_HISTORICAL_PROTECTION', 'unresolved >24h stays in ADMIN follow-up queue'),
 'AC-PAY-06-07': ('RETAIN_SIMULATOR_ONLY', 'late verified callback'),
 'AC-PAY-07-01': ('EXCLUDE_FROM_RELEASE_ACCEPTANCE', 'provider refund execution disabled (refund-enabled=false); code retained'),
 'AC-PAY-07-02': ('RETAIN_REQUIRED_RELEASE', 'MOCK/FREE/non-admin/scanned refused, no money command'),
 'AC-PAY-07-03': ('RETAIN_SIMULATOR_ONLY', 'F-09: ambiguous refund never permits a second command; financial safety'),
 'AC-PAY-08-01': ('RETAIN_REQUIRED_RELEASE', 'FREE'), 'AC-PAY-08-02': ('RETAIN_REQUIRED_RELEASE', 'positive total never FREE'), 'AC-PAY-08-03': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-09-01': ('RETAIN_REQUIRED_RELEASE', 'ADMIN lookup FREE/MOCK/VNPAY(historical); read-only, no provider call'),
 'AC-PAY-09-02': ('RETAIN_REQUIRED_RELEASE', ''), 'AC-PAY-09-03': ('RETAIN_REQUIRED_RELEASE', ''),
 'AC-PAY-10-01': ('RETAIN_SIMULATOR_ONLY', 'late capture -> REFUND_REQUIRED, one obligation'), 'AC-PAY-10-02': ('RETAIN_SIMULATOR_ONLY', ''),
 'AC-PAY-10-03': ('RETAIN_SIMULATOR_ONLY', ''), 'AC-PAY-10-04': ('RETAIN_SIMULATOR_ONLY', ''), 'AC-PAY-10-05': ('RETAIN_SIMULATOR_ONLY', ''), 'AC-PAY-10-06': ('RETAIN_SIMULATOR_ONLY', 'unresolved collection never auto-failed'),
 'AC-PAY-10-07': ('RETAIN_REQUIRED_RELEASE', 'ADMIN disposition with actor/time/evidence; MOCK obligations close as NON_FINANCIAL (never a monetary refund)'),
}
rows = []
def fr_row(fr, impact, treat, why, hist, tl, owner):
    r = req[fr]
    rows.append(dict(row_type='FR', requirement_id=fr, acceptance_id='', title=r['title'], priority=r['priority'], current_owner_batch=owner,
                     scope_impact=impact, proposed_treatment=treat, rationale=why, historical_dependency=hist, requires_tl_approval=tl,
                     ac_count=len(ac_by_fr.get(fr, []))))
fr_row('FR-PAY-01', 'MODIFY', 'MODIFY_ADD_MOCK_VARIANT', 'AC-PAY-01-01 is VNPay-specific; AC-01-02..05 are provider-agnostic', 'none', 'YES', 'BATCH-05')
fr_row('FR-PAY-02', 'RETAIN', 'RETAIN_REQUIRED_RELEASE', 'provider-agnostic idempotency', 'none', 'NO', 'BATCH-05')
fr_row('FR-PAY-03', 'RETAIN', 'RETAIN_REQUIRED_RELEASE', 'status view for MOCK/FREE/historical VNPAY', 'historical row visible to owner', 'NO', 'BATCH-05')
fr_row('FR-PAY-04', 'EXCLUDE_ACCEPTANCE', 'RETAIN_SIMULATOR_ONLY', 'VNPay IPN: not a release behaviour; endpoint+code retained for historical record', 'historical PENDING', 'YES', 'BATCH-05')
fr_row('FR-PAY-05', 'EXCLUDE_ACCEPTANCE', 'RETAIN_SIMULATOR_ONLY', 'VNPay sync: not a release behaviour; bypasses recovery switch (F-01)', 'historical PENDING', 'YES', 'BATCH-05')
fr_row('FR-PAY-06', 'EXCLUDE_ACCEPTANCE', 'RETAIN_SIMULATOR_ONLY + RETAIN_HISTORICAL_PROTECTION', 'reconciliation engine kept; recovery disabled at runtime', 'historical PENDING', 'YES', 'BATCH-05')
fr_row('FR-PAY-07', 'EXCLUDE_ACCEPTANCE', 'EXCLUDE (07-01) / RETAIN (07-02) / SIMULATOR (07-03)', 'provider refund excluded; refusal for MOCK/FREE required', 'no refund of historical record without provider evidence', 'YES', 'BATCH-05 (+B06 guard)')
fr_row('FR-PAY-08', 'RETAIN', 'RETAIN_REQUIRED_RELEASE', 'FREE acquisition is required', 'none', 'NO', 'BATCH-05')
fr_row('FR-PAY-09', 'RETAIN', 'RETAIN_REQUIRED_RELEASE', 'admin lookup; closes B02 WP-08B partial once per-TC evidence exists', 'historical row visible', 'NO', 'BATCH-05 (B02 deferred)')
fr_row('FR-PAY-10', 'EXCLUDE_ACCEPTANCE', 'RETAIN_SIMULATOR_ONLY (10-01..06) / RETAIN (10-07)', 'late-capture financial safety kept on simulator; no real capture in release', 'protects historical PENDING if later captured', 'YES', 'BATCH-05')
for f, why, hist, tl in [
    ('FR-RES-03', 'BRule-003/PD-02: protected PENDING payment never auto-released; MOCK never stays PENDING so guard serves only the historical record', 'protected VNPAY PENDING hold', 'NO'),
    ('FR-RES-04', 'SUP-IV-03: stuck PENDING counts toward account cap', 'same', 'NO'),
    ('FR-RES-05', 'buyer cancel refused for protected hold', 'same', 'NO'),
    ('FR-EVT-03', 'cancel event with unfulfilled obligations', 'same', 'NO'),
    ('FR-EVT-10', 'AC-EVT-10-01..03: "refund" wording must read as non-financial disposition for MOCK/FREE (PD-12); real obligation only for historical VNPAY', 'protected VNPAY PENDING', 'YES (wording clarification)'),
    ('FR-TKT-01', 'issuance is payment-agnostic (outbox payment-completed)', 'none', 'NO'),
    ('FR-TKT-02', 'failed MOCK payment cancels ticket and releases quota', 'none', 'NO'),
    ('FR-TKT-08', 'recovery of interrupted issuance applies to MOCK/FREE; TC-TKT-08-S1 alert gap -> B12', 'none', 'NO'),
    ('FR-TKT-06', 'void implies no refund', 'none', 'NO'),
    ('FR-CPN-03', '100% coupon -> FREE path', 'none', 'NO'),
    ('FR-RPT-01', 'BRule-020 counts "confirmed (simulated/sandbox)" payments, but B05 SUP-ENV-04 and B06 XB-B11-01 plan revenue = VNPAY_PRODUCTION only: dashboard revenue would be zero in a MOCK-only release (decision D-05)', 'none', 'YES'),
    ('FR-RPT-02', 'payments CSV exposes provider column; keep MOCK rows labelled as simulated', 'none', 'YES (with RPT-01)'),
    ('FR-NTF-02', 'event-cancellation notice must not promise monetary refund for MOCK/FREE', 'none', 'NO'),
    ('FR-IDN-05', 'verified-email gate for new payment retained', 'none', 'NO'),
]:
    r = req[f]
    rows.append(dict(row_type='FR', requirement_id=f, acceptance_id='', title=r['title'], priority=r['priority'], current_owner_batch='see BA domain',
                     scope_impact='CLARIFY' if 'YES' in tl else 'RETAIN', proposed_treatment='RETAIN_WITH_REGRESSION' if 'YES' not in tl else 'CLARIFY_BA_TEXT',
                     rationale=why, historical_dependency=hist, requires_tl_approval=tl, ac_count=len(ac_by_fr.get(f, []))))
for a, (t, n) in AC_T.items():
    fr = 'FR-' + '-'.join(a.split('-')[1:3])
    rows.append(dict(row_type='AC', requirement_id=fr, acceptance_id=a, title='', priority='Must', current_owner_batch='BATCH-05',
                     scope_impact={'MODIFY_ADD_MOCK_VARIANT': 'MODIFY', 'RETAIN_REQUIRED_RELEASE': 'RETAIN', 'RETAIN_SIMULATOR_ONLY': 'QA_ONLY_SIMULATION',
                                   'RETAIN_HISTORICAL_PROTECTION': 'HISTORICAL_PROTECTION', 'EXCLUDE_FROM_RELEASE_ACCEPTANCE': 'EXCLUDE_ACCEPTANCE'}[t],
                     proposed_treatment=t, rationale=n, historical_dependency='see FR row', requires_tl_approval='YES' if t in ('MODIFY_ADD_MOCK_VARIANT', 'EXCLUDE_FROM_RELEASE_ACCEPTANCE') else 'covered by CR-SCOPE-002 approval',
                     ac_count=1))
assert len(AC_T) == 42 and all(k in {a['id'] for a in ac} for k in AC_T)
wcsv('requirement-scope-impact.csv', rows)

# ------------------------------------------------------------------ payment-component-classification.csv
RR, RQ, RH, EX, TR = 'RETAIN_REQUIRED', 'RETAIN_QA_ONLY', 'RETAIN_HISTORICAL_COMPATIBILITY', 'EXCLUDE_CURRENT_RELEASE', 'REQUIRES_TECHNICAL_REVIEW'
P = 'backend/ticketing-platform/src/main/java/com/ticketing/payment/'
comp = [
 ('PC-01', 'MOCK customer checkout (CreatePaymentRequestApplicationService.processNewPaymentRequest + MockPaymentGatewayAdapter)', P + 'application/service/CreatePaymentRequestApplicationService.java', RR, 'Required release payment; synchronous; success-rate default 0.9 (see PC-23)', 'FR-PAY-01..03'),
 ('PC-02', 'FREE completion (completeFree, authoritative zero total)', P + 'application/service/CreatePaymentRequestApplicationService.java:115', RR, 'Runs before method resolution so it is independent of every capability switch', 'FR-PAY-08'),
 ('PC-03', 'Payment capability registry (PaymentCapabilities) and GET /api/payment/capabilities', P + 'application/service/PaymentCapabilities.java', RR, 'Server decides methods; client cannot pick; guard "production refuses MOCK/forceOutcome" only fires for VNPAY_PRODUCTION (F-02)', 'SUP-CP-01..04'),
 ('PC-04', 'Payment lifecycle model PaymentRequest/PaymentStatus incl. REFUND_REQUIRED, REFUNDED', P + 'domain/model/PaymentStatus.java', RR, 'State integrity incl. provenance column provider_environment (V17)', 'FR-PAY-03'),
 ('PC-05', 'Payment request identity / idempotent replay (one payment per reservation, method-conflict rules)', P + 'application/service/CreatePaymentRequestApplicationService.java:87', RR, 'BRule-006', 'FR-PAY-02'),
 ('PC-06', 'Transactional outbox events PaymentCompleted/Failed -> catalog PaymentEventListener -> ticket issuance', 'backend/ticketing-platform/src/main/java/com/ticketing/catalog/infrastructure/messaging/PaymentEventListener.java', RR, 'Async issuance shared by MOCK/FREE; B06 verified', 'FR-TKT-01/02/08'),
 ('PC-07', 'Buyer status lookup GET /api/payment/requests/by-reservation/{id}', P + 'web/PaymentController.java:64', RR, 'DB only', 'FR-PAY-03'),
 ('PC-08', 'Admin payment lookup/list/provider-events (AdminPaymentController GET)', P + 'web/AdminPaymentController.java', RR, 'DB only; shows historical VNPAY row; closes B02 WP-08B once evidenced', 'FR-PAY-09'),
 ('PC-09', 'Financial cases, dispositions, acknowledge (AdminFinancialCaseApplicationService, V17 tables)', P + 'application/service/AdminFinancialCaseApplicationService.java', RR, 'MOCK/FREE non-financial disposition (F6-09) and historical obligation visibility', 'FR-PAY-10, FR-EVT-10'),
 ('PC-10', 'Catalog guards: ReservationPaymentGuardAdapter, RefundClaimGuardAdapter, EventCancellationObligationAdapter, CatalogReservationPricingAdapter', P + 'infrastructure/catalog/', RR, 'Pending-payment hold protection, cancellation obligations, pricing snapshot', 'FR-RES-03/05, FR-EVT-10'),
 ('PC-11', 'Test-only forceOutcome hook (request field + ticketing.payment.allow-force-outcome)', P + 'application/service/CreatePaymentRequestApplicationService.java:112', RQ, 'Default false in application.properties and docker-compose; .env.example sets true (F-02)', 'FR-PAY-01 AC-01-03'),
 ('PC-12', 'Provider Simulator: in-process signed VNPay fake used by ITs (no production class)', 'backend/ticketing-platform/src/test/java/com/ticketing/PaymentProviderRegistryIT.java; PaymentRecoveryIT.java; VnpayPaymentFlowIT.java', RQ, 'Only runtime-less simulator exists; "Provider Simulator for Dev/QA" has no deployable component (F-14)', 'QA'),
 ('PC-13', 'Dataset v4.0 seeder (MOCK COMPLETED/FAILED, FREE via public APIs)', 'backend/ticketing-platform/scripts/seed-standard-reservation-dataset-v4.ps1', RQ, 'Requires allow-force-outcome=true for the run only', 'QA'),
 ('PC-14', 'VNPay hosted-page initiation (startOnlinePayment, buildPaymentUrl, VnpayAmountPolicy)', P + 'application/service/CreatePaymentRequestApplicationService.java:160', EX, 'Disabled by vnpay.initiation-enabled=false; code retained', 'FR-PAY-01 AC-01-01'),
 ('PC-15', 'VNPay IPN endpoint and handler (GET /api/payment/vnpay/ipn, handleIpn)', P + 'web/PaymentController.java:78', RH, 'Bean-gated (404 when vnpay.enabled=false); permitAll but HMAC-verified; may settle the historical PENDING payment if a signed callback arrives', 'FR-PAY-04'),
 ('PC-16', 'VNPay buyer sync (POST /api/payment/vnpay/sync/{txnRef}) and web/mobile callers', P + 'application/service/OnlinePaymentApplicationService.java:139', TR, 'Calls provider.query() without checking vnpay.recovery-enabled (F-01); mobile auto-calls it for non-terminal payments', 'FR-PAY-05'),
 ('PC-17', 'Durable reconciliation engine (claimDueReconciliations, ReconciliationSchedule) and PaymentReconciliationJob', P + 'infrastructure/scheduling/PaymentReconciliationJob.java', RH, 'Job runs every 60 s but calls the provider only when recovery-enabled=true (default false); needed to resolve the historical record later', 'FR-PAY-06'),
 ('PC-18', 'VnpayGateway (query, refund, lookupRefund) and VnpaySigner', P + 'infrastructure/vnpay/VnpayGateway.java', RH, 'Outbound HTTP only when invoked by PC-16/PC-17/PC-19; required to verify historical callbacks', 'FR-PAY-04..06'),
 ('PC-19', 'Provider refund execution (PaymentRefundApplicationService.refund/process/reconcile, POST /api/payment/requests/{id}/refund)', P + 'application/service/PaymentRefundApplicationService.java:99', EX, 'Guard: refund-enabled default false -> 409 before any claim; reconcile skips unsent CLAIMED; auto-submit default false', 'FR-PAY-07'),
 ('PC-20', 'Refund claim guards (D-15 usage guard, lineage guard, F-09 ambiguity rules)', P + 'application/service/PaymentRefundApplicationService.java', RR, 'Safety logic must stay verified even though submission is disabled', 'AC-PAY-07-02/03'),
 ('PC-21', 'Provider event history (payment_provider_events, ProviderEventJdbcAdapter)', P + 'infrastructure/persistence/ProviderEventJdbcAdapter.java', RH, 'Provenance of the historical record; never rewrite', 'SUP-PE-01/02'),
 ('PC-22', 'Runtime config: ticketing.payment.vnpay.* (tmn-code, hash-secret, urls), legacy ticketing.payment.provider fallback', 'backend/ticketing-platform/src/main/resources/application.properties:134-145', RH, 'Secrets only in ignored .env; legacy provider property remains a fallback', 'config'),
 ('PC-23', 'MOCK success-rate (ticketing.payment.success-rate=0.9)', 'backend/ticketing-platform/src/main/resources/application.properties:80', TR, 'With customer checkout on, 10% of unforced MOCK payments fail randomly; keep for "intermittent network" demo or set 1.0 (D-04)', 'FR-PAY-01'),
 ('PC-24', 'Reconciliation / recovery for the historical PENDING VNPAY payment (suspended)', 'docs/design/batch-05/13-Scope-Change-Record-Mock-Based-Acceptance.md#5', RH, 'Preserve; resume only on authoritative signed provider result', 'AC-PAY-06-*'),
 ('PC-25', 'Cloudflare tunnel and restricted IPN proxy (scripts/vnpay-ipn-proxy.mjs, cloudflared logs)', 'scripts/vnpay-ipn-proxy.mjs', EX, 'No public tunnel required for the release; B05 evidence says processes were stopped (not re-verified here)', 'G5-A'),
 ('PC-26', 'Truststore script for VNPay TLS (create-ticketing-truststore.ps1)', 'scripts/create-ticketing-truststore.ps1', EX, 'Only needed for real provider TLS', 'G5'),
 ('PC-27', 'Sandbox gate TCs SUP-SX-01..09 and DWP-EXT-PAY work package', 'docs/design/batch-05/14-Deferred-External-Payment-Integration-WP.md', EX, 'Stay DEFERRED_EXTERNAL; never PASS', 'G5-A..D'),
 ('PC-28', 'Frontend Checkout.jsx / paymentService.js (capability-driven method list; MOCK notice)', 'frontend/src/pages/CheckoutPage/Checkout.jsx', RR, 'Only server-offered methods are shown', 'SUP-WB-01'),
 ('PC-29', 'Frontend PaymentGateway.jsx / VNPay return handling', 'frontend/src/pages/PaymentPage/PaymentGateway.jsx', RH, 'Needed so owner of the historical payment can see state; not offered for new payments', 'SUP-WB-02'),
 ('PC-30', 'Admin payments UI with historical PENDING banner', 'frontend/src/pages/AdminPaymentsPage/AdminPayments.jsx', RR, 'Visibility of unresolved record', 'FR-PAY-09'),
 ('PC-31', 'Mobile checkout (POST without method; auto sync; "Mo cong thanh toan VNPay" button)', 'mobile/src/app/checkout/[id].tsx', TR, 'No capabilities call; calls sync (PC-16) for non-terminal payments; button only if paymentUrl exists (historical)', 'FR-PAY-05 / PD-09'),
 ('PC-32', 'V3/V6/V13/V17 payment migrations (provider, refund tracking, reconciliation, financial cases)', 'backend/ticketing-platform/src/main/resources/db/migration/', RH, 'Applied history; never edit', 'schema'),
 ('PC-33', 'Revenue reporting over payments (EventReportService) and planned VNPAY_PRODUCTION-only filter (XB-B11-01, SUP-ENV-04)', 'backend/ticketing-platform/src/main/java/com/ticketing/reporting/application/EventReportService.java:96', TR, 'Currently counts every COMPLETED payment; planned filter would zero revenue in a MOCK-only release (D-05)', 'FR-RPT-01'),
]
wcsv('payment-component-classification.csv', [dict(component_id=a, component=b, source=c, classification=d, current_state_and_rationale=e, requirement_refs=f,
                                                   delete_allowed='NO (read-only review; no source removal)') for a, b, c, d, e, f in comp])

# ------------------------------------------------------------------ payment-entry-point-inventory.csv
def ep(i, kind, ident, auth, switch, default, ext, verdict, finding=''):
    return dict(entry_id=i, kind=kind, identifier=ident, authorization=auth, controlling_switch=switch, default_state=default,
                can_reach_external_provider=ext, static_verdict=verdict, runtime_verified='NO (static source/config review only)', finding_ref=finding)
eps = [
 ep('EP-01', 'HTTP', 'POST /api/payment/requests', 'authenticated buyer (owner of reservation)', 'method resolved by PaymentCapabilities; VNPAY needs vnpay.enabled AND vnpay.initiation-enabled', 'initiation=false -> VNPAY rejected (PaymentMethodUnavailable)', 'NO unless both VNPay switches true', 'PASS_STATIC: single initiation entry point; FREE resolved before method; forceOutcome refused unless allow-force-outcome'),
 ep('EP-02', 'HTTP', 'GET /api/payment/capabilities', 'authenticated', 'snapshotFor(email)', 'MOCK listed if enabled (+customer checkout or authorized account); VNPAY only if initiation enabled', 'NO', 'PASS_STATIC: MOCK appears with purpose CUSTOMER (customer-checkout true) or TEST (authorized accounts only)'),
 ep('EP-03', 'HTTP', 'GET /api/payment/requests/by-reservation/{id}', 'authenticated owner', '-', 'on', 'NO', 'PASS_STATIC: DB read'),
 ep('EP-04', 'HTTP', 'POST /api/payment/vnpay/sync/{txnRef}', 'authenticated owner of the reservation', 'bean exists only when vnpay.enabled=true; NOT gated by vnpay.recovery-enabled', 'bean absent -> 404; B05 Dev config had vnpay.enabled=true', 'YES (querydr) when bean present and payment PENDING or recently closed', 'FAIL_STATIC: outbound provider call and possible settlement independent of the recovery switch', 'F-01'),
 ep('EP-05', 'HTTP', 'GET /api/payment/vnpay/ipn', 'permitAll; HMAC-verified', 'bean-gated', 'bean absent -> 404', 'NO (inbound only)', 'CONDITIONAL: with vnpay.enabled=true a correctly signed callback can still settle the historical PENDING payment (by design); no simulated callback may be sent to it', 'F-01'),
 ep('EP-06', 'HTTP', 'POST /api/payment/requests/{id}/refund', 'ROLE_ADMIN', 'bean-gated + ticketing.payment.vnpay.refund-enabled (default false)', 'bean absent -> 404; flag false -> 409 before claim', 'NO by default', 'PASS_STATIC: Batch06ClosureIT#TC_XB_04 asserts flag false and refund service bean absent under test config'),
 ep('EP-07', 'HTTP', 'GET /api/admin/payments, /by-reservation/{id}, /{id}, /{id}/provider-events, /{id}/financial-cases', 'ROLE_ADMIN', '-', 'on', 'NO', 'PASS_STATIC: read-only DB (B02 WP-08 design: no provider call)'),
 ep('EP-08', 'HTTP', 'GET /api/admin/payments/financial-cases[/{id}]; POST .../acknowledge, .../dispositions', 'ROLE_ADMIN', '-', 'on', 'NO', 'PASS_STATIC: DB only; real-provider obligations cannot be closed by a note (SUP-FC-06, PARTIAL evidence)'),
 ep('EP-09', 'Scheduler', 'PaymentReconciliationJob.run (60 s)', 'system', 'bean only when vnpay.enabled; body gated by vnpay.recovery-enabled', 'recovery=false -> no provider traffic', 'NO by default', 'PASS_STATIC: reconcile() (incl. refunds.reconcile()) sits inside the recovery guard'),
 ep('EP-10', 'Scheduler', 'catalog ExpireReservationsJob / WaitlistPromotionJob / outbox relay', 'system', '-', 'on', 'NO', 'PASS_STATIC: only payment module classes depend on OnlinePaymentPort/VnpayGateway (grep)'),
 ep('EP-11', 'Kafka', 'payment-completed/failed -> PaymentEventListener', 'internal', '-', 'on', 'NO', 'PASS_STATIC: in-process module contract'),
 ep('EP-12', 'Config', 'ticketing.payment.* defaults (application.properties, .env.example, docker-compose.yml)', 'operator', 'see rows', 'app default: provider=mock => MOCK on, VNPay off; force-outcome false; .env.example: force-outcome TRUE; compose passes only TICKETING_PAYMENT_PROVIDER and VNPAY_* values (not enabled/initiation/recovery/refund flags)', 'NO by default', 'CONDITIONAL: .env.example enables forceOutcome; VNPAY_PRODUCTION guard cannot fire in a MOCK-only release', 'F-02'),
 ep('EP-13', 'Script', 'scripts/vnpay-ipn-proxy.mjs + cloudflared', 'operator', 'manual start', 'B05 evidence: stopped 2026-12-12; not re-verified', 'inbound only', 'NOT_REQUIRED for release; live process check deferred to authorized checkpoint'),
 ep('EP-14', 'Frontend', 'Checkout.jsx method list from /capabilities', 'buyer', 'server capabilities', 'MOCK shown with test notice', 'NO', 'PASS_STATIC'),
 ep('EP-15', 'Mobile', 'checkout/[id].tsx POST /api/payment/requests (no method) + syncPayment for non-terminal payments', 'buyer', 'server default method', 'server picks first startable method', 'YES via EP-04', 'CONDITIONAL: auto-sync can trigger EP-04 for the historical payment', 'F-01'),
 ep('EP-16', 'Script', 'seed-standard-*-dataset-v3/v4/v5.ps1 (forceOutcome)', 'operator + admin API', 'allow-force-outcome=true required', 'false at run end per B05/B06 evidence', 'NO', 'QA_ONLY'),
 ep('EP-17', 'HTTP', 'Any other route creating a payment', '-', '-', '-', '-', 'PASS_STATIC: grep of payment controllers and PaymentRequestRepositoryPort writers shows no alternate creation API (guest/waitlist/coupon flows reuse EP-01 or create no payment)'),
]
wcsv('payment-entry-point-inventory.csv', eps)

# ------------------------------------------------------------------ assignment-traceability.csv
def N(*pre):
    return str(sum(len(v) for k,v in ac_by_fr.items() if any(k.startswith(p) for p in pre)))
at = [
 dict(item='Event', origin='ORIGINAL_APP07', canonical_fr='FR-EVT-01..10, FR-TYP-01..02', canonical_ac='FR-EVT '+N('FR-EVT')+' AC; FR-TYP '+N('FR-TYP')+' AC', owning_batch='BATCH-03', source='catalog/web/EventController.java; EventApplicationService; TicketTypeController', execution_evidence='B03: 145/148 TC PASS; frontend EventManagementPage', status='ACCEPTED_WITH_DEFERRED', remaining_work='FR-EVT-10 wording for MOCK; TC-EVT-07-03 partial (B04)'),
 dict(item='Ticket', origin='ORIGINAL_APP07', canonical_fr='FR-TKT-01..08, FR-RES-01..05', canonical_ac='TKT '+N('FR-TKT')+' AC; RES '+N('FR-RES')+' AC', owning_batch='BATCH-04/06', source='catalog/application/service Reserve/Confirm/Transfer/Void; TicketController; V16, V18', execution_evidence='B04 278/280; B06 138/140 TC; 803 backend tests', status='ACCEPTED_WITH_DEFERRED', remaining_work='TC-TKT-08-S1 alert (B12); TC-ND-05 (B11); per-TC mapping of B05 prereqs'),
 dict(item='Simulated payment', origin='ORIGINAL_APP07', canonical_fr='FR-PAY-01,02,03,08,09 (+10 safety)', canonical_ac='AC-PAY-01-02..05, 02-*, 03-*, 08-*, 09-*, 07-02, 10-07', owning_batch='BATCH-05', source='payment/application/service/CreatePaymentRequestApplicationService; MockPaymentGatewayAdapter; PaymentCapabilities', execution_evidence='B05: 9 TC REGRESSION_PASS; 25 partial; 131 no per-TC evidence; live MOCK journeys in Dataset v4.0', status='PARTIAL: implemented, QA-debt open', remaining_work='RA worklist (179 rows); decisions D-03/D-04; F-01/F-02 corrections'),
 dict(item='Signed QR payload', origin='ORIGINAL_APP07', canonical_fr='FR-TKT-01, FR-CHK-04', canonical_ac='AC-TKT-01-*, AC-CHK-04-*, CT-11', owning_batch='BATCH-06 (issue) / BATCH-07 (verify)', source='catalog/infrastructure/security/TicketQrSigner.java (RS256), RsaKeyProvider, JwksController; key file ignored by git', execution_evidence='B06: TC_QR_01 opaque ids only; RsaKeyProviderTest; tamper/expiry CT-11 in B07 work', status='B06 ACCEPTED; verification side in B07 working tree', remaining_work='B07 acceptance of CT-11; QR retention/redaction (B12 OI-B06-07)'),
 dict(item='Check-in application', origin='ORIGINAL_APP07', canonical_fr='FR-CHK-01..05,08,09', canonical_ac='CHK '+N('FR-CHK-01','FR-CHK-02','FR-CHK-03','FR-CHK-04','FR-CHK-05','FR-CHK-08','FR-CHK-09')+' AC (excl. offline CHK-06/07)', owning_batch='BATCH-07', source='checkin/web/CheckinController.java (/api/checkin, /api/checkin/batch), CheckinDeviceController; web CheckinPage; mobile checkin.tsx', execution_evidence='B07 in progress (uncommitted); legacy tests exist; V19 untracked', status='IN_PROGRESS (B07, not accepted)', remaining_work='B07 acceptance; do not rely on working-tree evidence'),
 dict(item='Offline queue', origin='ORIGINAL_APP07', canonical_fr='FR-CHK-06, FR-CHK-07', canonical_ac='CHK-06 7 AC; CHK-07 5 AC', owning_batch='BATCH-08', source='frontend/src/services/checkinService.js, checkinCrypto.js; /api/checkin/batch; docs/design/batch-08 (untracked design)', execution_evidence='none accepted', status='NOT_ACCEPTED (design in working tree)', remaining_work='B08 implementation + D-15 per-device sync evidence'),
 dict(item='Duplicate detection', origin='ORIGINAL_APP07', canonical_fr='FR-CHK-05, FR-CHK-09', canonical_ac='AC-CHK-05-*, AC-CHK-09-*', owning_batch='BATCH-07', source='CheckinRecordRepositoryAdapter.tryAccept; entry_no unique index; V19 (untracked)', execution_evidence='B07 ITs in working tree; B06 XB-B07-01/02 handoff', status='IN_PROGRESS', remaining_work='B07 acceptance'),
 dict(item='Dashboard', origin='ORIGINAL_APP07', canonical_fr='FR-RPT-01..05, FR-CHK-08', canonical_ac='RPT '+N('FR-RPT')+' AC', owning_batch='BATCH-11', source='reporting/web/ReportController, EventAnalyticsController; checkin/web/CheckinDashboardController; ReportsPage', execution_evidence='legacy; B11 not started', status='NOT_ACCEPTED', remaining_work='B11; revenue semantics D-05 BEFORE B11 design freeze'),
 dict(item='Audit trail', origin='ORIGINAL_APP07', canonical_fr='FR-CHK-08, FR-IDN-11/12 audit, payment dispositions/provider events', canonical_ac='AC-CHK-08-*', owning_batch='BATCH-02/05/07', source='checkin_records; payment_dispositions; payment_provider_events; identity admin audit', execution_evidence='B02 admin audit accepted; B05 partial (SUP-FC-04, SUP-PE-*)', status='PARTIAL', remaining_work='SUP-FC-04/PE per-TC evidence; B07 AC-CHK-08; B12 orphan checkin_records (8)'),
 dict(item='Concurrency tests', origin='ORIGINAL_APP07', canonical_fr='FR-RES-02, CT-03', canonical_ac='AC-RES-02-*', owning_batch='BATCH-04/05/06', source='Batch04ConcurrencyMatrixIT, CanonicalConcurrencyIT, Batch06ClosureIT lock-order, PaymentRecoveryIT', execution_evidence='B04 278 PASS; B06 lock-order TC_CONC_LO_01; B05 SUP-RS/LK 14 TC without or with partial per-TC evidence', status='STRONG for reservation/ticket; payment races not per-TC evidenced', remaining_work='map SUP-RS-01..07, SUP-LK-01..05'),
 dict(item='Offline tests', origin='ORIGINAL_APP07', canonical_fr='FR-CHK-06/07', canonical_ac='see Offline queue', owning_batch='BATCH-08/16', source='none accepted', execution_evidence='none', status='NOT_STARTED (accepted scope)', remaining_work='B08 + B16'),
 dict(item='Clock-skew cases', origin='ORIGINAL_APP07', canonical_fr='no dedicated FR/AC in canonical BA (gap); related CT-11 exact validFrom/validUntil, V1 comment "defeats scanning-device clock skew"', canonical_ac='CT-11 only', owning_batch='BATCH-07/08/16', source='server-side validity from DB times; B07 design 01/17/22 mention skew', execution_evidence='none accepted', status='GAP: assignment requirement without canonical AC', remaining_work='propose TC set under FR-CHK-04/06 in B07/B08; execute in B16 (decision D-10)'),
 dict(item='Load test', origin='ORIGINAL_APP07', canonical_fr='NFR / CT-13 reference load (60 concurrent, p95<=2s)', canonical_ac='CT-13', owning_batch='BATCH-16', source='historical docs/qa/vt-048 (fake gateway, 60 tasks) only', execution_evidence='historical VT-048 not a release run', status='NOT_STARTED for release', remaining_work='B16 CT-13 run on final revision'),
 dict(item='Expanded: wallet/coupon/bundle/waitlist/guest/transfer/CSV/analytics/mobile', origin='EXPANDED_PRODUCT', canonical_fr='FR-CPN, FR-WLT, FR-GST, FR-TKT-05, FR-RPT-02..05', canonical_ac='-', owning_batch='B04/B06/B09/B10/B11', source='various', execution_evidence='B04/B06 accepted for reservation/transfer', status='not on the critical path of APP-07', remaining_work='do not prioritize over original items'),
]
wcsv('assignment-traceability.csv', at)
