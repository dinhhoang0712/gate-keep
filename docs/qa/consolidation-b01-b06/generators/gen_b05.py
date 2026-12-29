"""Generates b05-test-case-reconciliation.csv and remaining-assertion-worklist.csv from the ACTUAL B05 artifacts.
Read-only on inputs. Classification rules are explicit (see RULES) and documented in 08-B05-QA-Debt-Reconciliation.md."""
import csv, json, collections, sys
R = 'D:/Dev/project/reliable-event-ticketing/'
Q = R + 'docs/qa/consolidation-b01-b06/'
B5 = R + 'docs/qa/batch-05/'

tc = {r['id']: r for r in csv.DictReader(open(B5 + 'test-cases.csv', encoding='utf-8-sig'))}
disp = {r['tc_id']: r for r in csv.DictReader(open(B5 + 'tc-disposition-mock-scope.csv', encoding='utf-8-sig'))}
outst = {r['tc_id']: r for r in csv.DictReader(open(B5 + 'dwp-tc-map-outstanding.csv', encoding='utf-8-sig'))}
evid = {r['tc_id']: r for r in csv.DictReader(open(B5 + 'implementation-evidence.csv', encoding='utf-8-sig'))}

# ---- classes
MF = 'REQUIRED_MOCK_FREE_RELEASE'
SIM = 'REQUIRED_PROVIDER_SIMULATOR'
SH = 'SHARED_BUSINESS_INTEGRITY'
EXT = 'EXTERNAL_PROVIDER_ONLY_EXCLUDED'
HIS = 'HISTORICAL_COMPATIBILITY'
SUP = 'SUPERSEDED_WITH_TRACEABLE_REPLACEMENT'
FUT = 'FUTURE_BATCH_OBLIGATION'

def short(i): return i.replace('TC-', '')

primary = {}
secondary = {}
note = {}

def setp(ids, p, s='', n=''):
    for i in ids:
        i = 'TC-' + i if not i.startswith('TC-') and not i.startswith('SUP-') else i
        primary[i] = p; secondary[i] = s; note[i] = n

def rng(prefix, a, b, w=2):
    return [f'{prefix}-{k:0{w}d}' for k in range(a, b + 1)]

# FR level: buyer/admin API behaviours that are provider-agnostic -> MOCK/FREE release
setp(['PAY-01-02', 'PAY-01-03', 'PAY-01-04', 'PAY-01-05'], MF, SH, 'provider-agnostic initiation guards; run against provider=mock')
setp(['PAY-01-01'], SUP, MF, 'VNPay 5,000,000 initiation is not a release behaviour; replacement = MOCK initiation variant of the same AC (to be created as TC-PAY-01-01-M; original id preserved, not PASS)')
setp(rng('PAY-02', 1, 4), MF, SH, 'idempotent replay and concurrency are provider-agnostic')
setp(['PAY-03-01', 'PAY-03-02', 'PAY-03-04'], MF, SH)
setp(['PAY-03-03'], FUT, MF, 'LIVEWEB deferred isolated regression (B13 UI, B15/B16 live); MOCK async issuance state')
setp(rng('PAY-04', 1, 3), SIM, HIS, 'IPN stays reachable (bean-gated) for the historical PENDING payment; keep financial-safety proof on the signed simulator')
setp(rng('PAY-05', 1, 3), SIM, HIS, 'sync path; see finding F-01 (sync bypasses recovery switch)')
setp(rng('PAY-06', 1, 7), SIM, HIS, 'reconciliation state machine proven on simulator; recovery is disabled at runtime')
setp(['PAY-07-01'], EXT, SIM, 'provider refund happy path: feature excluded from release; simulator test retained as regression of the disabled path (TL decision D-07)')
setp(['PAY-07-02'], MF, SH, 'MOCK/FREE refund refusal is a required release assertion')
setp(['PAY-07-03'], SIM, EXT, 'F-09 ambiguous refund never allows a second command: financial safety, not downgraded to external-only')
setp(['PAY-08-01', 'PAY-08-02', 'PAY-08-03'], MF, SH)
setp(rng('PAY-09', 1, 3), MF, SH, 'FR-PAY-09 admin lookup incl. historical VNPAY row (read-only, no provider call)')
setp(rng('PAY-10', 1, 6), SIM, SH, 'late-capture obligation: financial safety kept on simulator')
setp(['PAY-10-07'], MF, SH, 'admin disposition; MOCK non-financial close path is the release-relevant variant')
# supplementary families
setp(rng('SUP-AU', 1, 6), SH, '', 'authorization / current authority; applies to every provider')
setp(['SUP-MN-01'], HIS, SIM, 'vnp_Amount scaling (D-14) - VNPay-specific; keeps historical amount interpretation')
setp(['SUP-MN-02', 'SUP-MN-04', 'SUP-MN-05'], MF, SH)
setp(['SUP-MN-03'], HIS, SIM, 'VNPay 12-digit ceiling; initiation disabled')
setp(['SUP-PR-01', 'SUP-PR-02'], HIS, SH, 'preserve XB-18/XB-16 legacy behaviours')
setp(['SUP-SG-01', 'SUP-SG-02', 'SUP-SG-05'], HIS, SIM, 'signature vectors of retained IPN/querydr verification; not downgraded: security')
setp(['SUP-SG-03', 'SUP-SG-04'], SIM, HIS)
setp(rng('SUP-CB', 1, 5), SIM, SH, 'callback financial safety on simulator')
setp(rng('SUP-PV', 1, 9), SIM, HIS, 'provider-verdict semantics (querydr codes); VNPay-specific but guards historical resolution')
setp(rng('SUP-RC', 1, 7), SIM, SH, 'durable reconciliation engine')
setp(rng('SUP-IV', 1, 4), SH, SIM, 'inventory protection of PENDING / REFUND_REQUIRED holds (B04 contract)')
setp(rng('SUP-FF', 1, 3), SH, SIM, 'fulfilment / outbox / Kafka redelivery; MOCK path shares it')
setp(rng('SUP-RS', 1, 7), SH, SIM, 'race matrix; MOCK/FREE participate in expiry/cancel/event-cancel races')
setp(['SUP-RT-01'], SH, SIM)
setp(['SUP-EC-01', 'SUP-EC-02'], SH, MF, 'event cancellation vs payment (B03/B05/B06)')
setp(['SUP-RF-01', 'SUP-RF-19'], SIM, SH, 'refund reason validation: submission is disabled -> guard only')
setp(rng('SUP-RF', 2, 18), SIM, SH, 'refund claim safety on simulator; refund submission is disabled in release')
setp(['SUP-FC-01', 'SUP-FC-02', 'SUP-FC-03', 'SUP-FC-04', 'SUP-FC-07', 'SUP-FC-08'], SH, SIM, 'financial cases are provider-agnostic')
setp(['SUP-FC-05', 'SUP-FC-09'], MF, SH, 'MOCK/FREE non-financial disposition; never a monetary refund')
setp(['SUP-FC-06'], SH, SIM, 'real-provider obligation cannot be closed by a note')
setp(['SUP-PE-01', 'SUP-PE-02'], HIS, SH, 'provider-event provenance of the historical record')
setp(['SUP-ENV-01', 'SUP-ENV-03'], SH, MF, 'provider_environment attribution (MOCK_SIMULATED / FREE)')
setp(['SUP-ENV-02'], HIS, SH, 'legacy VNPAY rows UNKNOWN_LEGACY / protected payment')
setp(['SUP-ENV-04'], SH, FUT, 'revenue environment filter conflicts with mock-only dashboard (TL decision D-05; B11)')
setp(rng('SUP-CP', 1, 3), MF, SH, 'capability registry decides what buyers can start')
setp(['SUP-CP-04'], MF, HIS, 'existing MOCK workflow unchanged')
setp(rng('SUP-LK', 1, 5), SH, SIM, 'lock order / OSIV audit of payment paths')
setp(rng('SUP-AD', 1, 5), MF, SH, 'admin payment DTO / queue / error contract')
setp(rng('SUP-WB', 1, 7), FUT, MF, 'Playwright live isolated stack; owner B13 (UI) / B15-B16 (live regression)')
setp(['SUP-WB-02'], FUT, HIS, 'browser return without authoritative confirmation: VNPay return page retained historically')
setp(rng('SUP-SX', 1, 9), EXT, '', 'real VNPay Sandbox / tunnel: excluded from current release; stays DEFERRED_EXTERNAL (not PASS)')
setp(rng('SUP-MG', 1, 8), HIS, SH, 'V17 migration guards on legacy shapes (financial invariants)')
setp(['SUP-MG-09'], FUT, HIS, 'main-database read-only preflight; V17 already applied (Flyway 18) - needs TL decision on retroactive evidence')
setp(rng('SUP-LG', 1, 10), HIS, SH, 'legacy regression; REGRESSION_PASS where recorded')
setp(['SUP-LG-11', 'SUP-LG-12'], FUT, HIS, 'isolated live regression B15/B16')
setp(['SUP-LG-13'], SUP, '', 'superseded tests rewritten; replacement mapping must be listed per old test (open)')
setp(['SUP-SEC-01'], SH, '')
setp(['SUP-SEC-02', 'SUP-DS-01', 'SUP-DS-02'], FUT, MF, 'operational procedure; owner B16/Owner+QA')

# fix ids: rng() for PAY gives 'PAY-0x-0y' -> TC-prefixed by setp; SUP ids keep as is
missing = [i for i in tc if i not in primary]
if missing:
    print('UNCLASSIFIED', missing); sys.exit(1)
extra = [i for i in primary if i not in tc]
if extra:
    print('UNKNOWN IDS', extra); sys.exit(1)

# ---- B06 evidence reuse: strict.  Only candidates; NEVER auto-PASS.
B06_CAND = {
    'SUP-RF-04': 'PaymentRefundBoundaryTest (12) - assertion review needed',
    'SUP-RF-05': 'PaymentRefundBoundaryTest; Batch06ClosureIT#TC_EC_02',
    'SUP-RF-06': 'PaymentRefundBoundaryTest (existing-claim block)',
    'SUP-RF-08': 'Batch06LifecycleIT lineage-aware refund guard; MigrationV18LineageIT',
    'SUP-RF-12': 'PaymentRefundBoundaryTest',
    'SUP-RF-14': 'Batch06ClosureIT#TC_XB_04 (flag default false; bean absent) - config assertion only',
    'SUP-RF-16': 'none directly; B06 financial_cases reconciliation SQL in evidence/ (not an assertion)',
    'SUP-RF-17': 'Batch06ClosureIT concurrency/lock-order tests (TC_CONC_LO_01) - different subject',
    'SUP-EC-01': 'Batch06ClosureIT#TC_EC_01_cancelBeforePaymentReleasesTheHold...',
    'SUP-EC-02': 'Batch06ClosureIT#TC_EC_02..TC_EC_05, TC_EC_08_TC_EC_09',
    'SUP-FC-05': 'F6-09 non-financial closure tests (Batch06LifecycleIT/Batch06ClosureIT)',
    'SUP-FC-09': 'F6-09 / PD-12: MOCK/FREE never produce monetary refund',
    'SUP-CP-01': 'Batch06ClosureIT#TC_XB_04 (capability snapshot excludes VNPAY under test config)',
    'SUP-CP-03': 'Batch06ClosureIT#TC_XB_04',
    'SUP-LG-02': 'PaymentRecoveryIT +9 in B06 (already REGRESSION_PASS in B05 mapping)',
    'PAY-07-02': 'PaymentRefundBoundaryTest (MOCK/FREE refusal); Batch06ClosureIT#TC_XB_04',
    'PAY-07-01': 'none (provider refund disabled)',
    'PAY-07-03': 'VnpayGatewayTest refund lookup; PaymentRecoveryIT crash windows',
    'SUP-RS-04': 'Batch06ClosureIT#TC_EC_08_TC_EC_09; CanonicalLateIpnIT',
    'SUP-IV-04': 'none (B04 obligation F04-26)',
}
BC = {k if k.startswith('SUP-') else 'TC-' + k: v for k, v in B06_CAND.items()}

def reuse_verdict(i):
    if i in BC and BC[i].startswith('none'):
        return 'NO_B06_EVIDENCE'
    if i in BC:
        return 'CANDIDATE_REQUIRES_ASSERTION_LEVEL_REVIEW'
    return 'NO_B06_EVIDENCE'

# ---- release requirement
def release_req(i, p):
    d = disp[i]['disposition']
    if p == EXT:
        return 'EXCLUDED_FROM_RELEASE_STAYS_DEFERRED_NOT_PASS'
    if p == FUT:
        return 'DEFERRED_TO_FUTURE_BATCH_OBLIGATION'
    if p == SUP:
        return 'REPLACEMENT_REQUIRED_BEFORE_RELEASE'
    if d == 'VERIFIED':
        return 'ALREADY_REGRESSION_VERIFIED'
    return 'MUST_HAVE_EXECUTION_EVIDENCE_BEFORE_RELEASE'

FIN = lambda i: outst[i]['financial_or_security_assertion'] if i in outst else ('YES' if tc[i]['mandatory_basis'] in ('FINANCIAL_INVARIANT', 'SECURITY_INVARIANT') else 'NO')

OWNER = {MF: 'B15/B16 verification (QA mapping task DWP-TC-MAP)', SIM: 'DWP-TC-MAP (QA) - payment module simulator ITs',
         SH: 'DWP-TC-MAP (QA) shared integrity ITs', EXT: 'DWP-EXT-PAY (future external integration)',
         HIS: 'DWP-TC-MAP (QA) historical compatibility', SUP: 'QA: author replacement then map',
         FUT: 'B13/B15/B16 or B12 per row'}

rows = []
for i, r in tc.items():
    p = primary[i]
    d = disp[i]
    rows.append({
        'tc_id': i, 'fr': r['fr'], 'ac': r['ac'], 'title': r['title'], 'level': r['level'], 'type': r['type'],
        'mandatory_basis': r['mandatory_basis'], 'b05_disposition': d['disposition'], 'b05_evidence_status': d['evidence_status'] or 'NONE',
        'b05_executed_by_test': d['executed_by_test'],
        'consolidated_class': p, 'secondary_class': secondary[i],
        'financial_or_security_invariant': FIN(i),
        'downgrade_to_external_only_forbidden': 'YES' if (FIN(i) == 'YES' and p != EXT) else 'N/A' if p == EXT else 'NO',
        'release_requirement': release_req(i, p),
        'b06_evidence_reuse': reuse_verdict(i), 'b06_candidate': BC.get(i, ''),
        'consolidated_status': ('NOT_PASS_' + d['disposition']) if d['disposition'] != 'VERIFIED' else 'REGRESSION_PASS_PER_B05_EVIDENCE',
        'classification_note': note[i], 'owner_of_remaining_work': OWNER[p],
    })

fn = ['tc_id', 'fr', 'ac', 'title', 'level', 'type', 'mandatory_basis', 'b05_disposition', 'b05_evidence_status', 'b05_executed_by_test',
      'consolidated_class', 'secondary_class', 'financial_or_security_invariant', 'downgrade_to_external_only_forbidden',
      'release_requirement', 'b06_evidence_reuse', 'b06_candidate', 'consolidated_status', 'classification_note', 'owner_of_remaining_work']
with open(Q + 'b05-test-case-reconciliation.csv', 'w', newline='', encoding='utf-8') as f:
    w = csv.DictWriter(f, fieldnames=fn); w.writeheader(); w.writerows(rows)

# ---- remaining assertion worklist: every TC that is not VERIFIED, one row per TC with the exact remaining assertion
work = []
n = 0
for r in rows:
    i = r['tc_id']
    if r['b05_disposition'] == 'VERIFIED':
        continue
    n += 1
    t = tc[i]
    asserts = t['assertions']
    if r['b05_disposition'] == 'PARTIALLY_VERIFIED':
        action = 'COMPLETE_MISSING_ASSERTIONS'
        rem = 'Assertions beyond recorded partial coverage (' + (r['b05_executed_by_test'] or 'see implementation-evidence.csv') + '); full assertion list: ' + asserts
    elif r['b05_disposition'] == 'NO_PER_TC_EVIDENCE_NOT_CLAIMED':
        action = 'MAP_OR_EXECUTE'
        rem = 'Map TC to an executed test and record per-assertion evidence, or write the missing IT. Assertions: ' + asserts
    elif r['b05_disposition'] == 'DEFERRED_EXTERNAL_DEPENDENCY':
        action = 'KEEP_DEFERRED_EXTERNAL'
        rem = 'Requires approved external provider Sandbox; excluded from current release; must remain DEFERRED, not PASS'
    elif r['b05_disposition'] == 'DEFERRED_ISOLATED_REGRESSION':
        action = 'RUN_ISOLATED_LIVE'
        rem = 'Playwright live on isolated stack (B15/B16)'
    else:
        action = 'RUN_OPERATIONAL_GATE'
        rem = 'Operational/migration gate procedure: ' + asserts[:200]
    prio = ('P1' if (r['financial_or_security_invariant'] == 'YES' and r['consolidated_class'] in (SIM, SH, MF, HIS)) else
            'P2' if r['consolidated_class'] in (MF, SIM, SH, HIS) else
            'P4' if r['consolidated_class'] == EXT else 'P3')
    work.append({'work_id': f'RA-{n:03d}', 'tc_id': i, 'fr': r['fr'], 'ac': r['ac'], 'consolidated_class': r['consolidated_class'],
                 'priority': prio, 'action': action, 'financial_or_security_invariant': r['financial_or_security_invariant'],
                 'level': r['level'], 'owning_wp_b05': t['owning_wp'], 'candidate_b06_evidence': r['b06_candidate'],
                 'remaining_assertion': rem, 'exit_criterion': 'status stays NOT_RUN/NOT_CLAIMED until executed with per-assertion evidence on the final source revision',
                 'target_gate': OWNER[r['consolidated_class']]})
wf = list(work[0].keys())
with open(Q + 'remaining-assertion-worklist.csv', 'w', newline='', encoding='utf-8') as f:
    w = csv.DictWriter(f, fieldnames=wf); w.writeheader(); w.writerows(work)

# ---- summary for reports
cc = collections.Counter(r['consolidated_class'] for r in rows)
dd = collections.Counter(r['b05_disposition'] for r in rows)
cross = collections.Counter((r['b05_disposition'], r['consolidated_class']) for r in rows)
pr = collections.Counter(w['priority'] for w in work)
fin = collections.Counter((r['b05_disposition'], r['financial_or_security_invariant']) for r in rows)
ru = collections.Counter(r['b06_evidence_reuse'] for r in rows)
summary = {'total': len(rows), 'by_class': cc, 'by_disposition': dd, 'worklist_total': len(work), 'worklist_priority': pr,
           'fin_sec_by_disp': {f'{k[0]}|{k[1]}': v for k, v in fin.items()}, 'b06_reuse': ru,
           'cross': {f'{k[0]}|{k[1]}': v for k, v in cross.items()}}
print(json.dumps(summary, indent=1, default=dict))
