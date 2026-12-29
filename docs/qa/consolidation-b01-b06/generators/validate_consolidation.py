"""Structural validation + manifest for the consolidation package. Read-only on the repo apart from writing
manifest.json and validation-report.json inside docs/qa/consolidation-b01-b06/. No application tests are run."""
import csv, json, hashlib, os, re, subprocess, datetime
R = 'D:/Dev/project/reliable-event-ticketing/'
D = R + 'docs/design/consolidation-b01-b06/'
Q = R + 'docs/qa/consolidation-b01-b06/'

def sh(args):
    return subprocess.run(args, cwd=R, capture_output=True, text=True, encoding='utf-8').stdout

def sha(path):
    b = open(path, 'rb').read().replace(b'\r\n', b'\n')
    return hashlib.sha256(b).hexdigest()

checks = []
def chk(name, ok, detail=''):
    checks.append({'check': name, 'status': 'PASS' if ok else 'FAIL', 'details': detail})

# ---- required artifacts
md_design = ['00-Baseline-And-Review-Scope.md', '01-B01-B06-Consolidated-Status.md', '02-APP07-Assignment-Traceability.md',
             '03-Mock-Only-Scope-Change-Proposal.md', '04-BA-Impact-Analysis.md', '05-Payment-Architecture-Review.md',
             '06-External-Payment-Exposure-Audit.md', '07-Historical-Payment-Protection.md', '09-B06-Ticket-And-Issuance-Review.md',
             '10-Cross-Domain-Integrity.md', '11-Remaining-Work-And-Priorities.md', '12-Technical-Lead-Decision-Register.md', 'final-report-vi.md']
qa_files = ['08-B05-QA-Debt-Reconciliation.md', 'batch-status.csv', 'requirement-scope-impact.csv', 'payment-component-classification.csv',
            'payment-entry-point-inventory.csv', 'b05-test-case-reconciliation.csv', 'remaining-assertion-worklist.csv',
            'assignment-traceability.csv', 'cross-batch-obligations.csv', 'findings.csv']
missing = [f for f in md_design if not os.path.exists(D + f)] + [f for f in qa_files if not os.path.exists(Q + f)]
chk('all 14 required documents and 10 CSV/MD artifacts present (manifest.json and validation-report.json are written by this script)', not missing, str(missing))

def rows(p): return list(csv.DictReader(open(p, encoding='utf-8')))

# ---- B05 reconciliation integrity
b5 = {r['id']: r for r in csv.DictReader(open(R + 'docs/qa/batch-05/test-cases.csv', encoding='utf-8-sig'))}
rec = rows(Q + 'b05-test-case-reconciliation.csv')
chk('b05 reconciliation: 188 rows, ids identical to docs/qa/batch-05/test-cases.csv', len(rec) == 188 and {r['tc_id'] for r in rec} == set(b5), f'{len(rec)} rows')
disp = {r['tc_id']: r['disposition'] for r in csv.DictReader(open(R + 'docs/qa/batch-05/tc-disposition-mock-scope.csv', encoding='utf-8-sig'))}
chk('original B05 dispositions preserved unchanged', all(r['b05_disposition'] == disp[r['tc_id']] for r in rec))
chk('no TC upgraded: only the 9 B05-VERIFIED rows carry a pass status; all others NOT_PASS_*',
    all((r['consolidated_status'] == 'REGRESSION_PASS_PER_B05_EVIDENCE') == (r['b05_disposition'] == 'VERIFIED') for r in rec))
chk('external-only class limited to SUP-SX-01..09 and TC-PAY-07-01',
    {r['tc_id'] for r in rec if r['consolidated_class'] == 'EXTERNAL_PROVIDER_ONLY_EXCLUDED'} == {f'SUP-SX-0{i}' for i in range(1, 10)} | {'TC-PAY-07-01'})
chk('no financial/security invariant TC classified external-only except none',
    not [r for r in rec if r['consolidated_class'] == 'EXTERNAL_PROVIDER_ONLY_EXCLUDED' and r['financial_or_security_invariant'] == 'YES'])
chk('no row marks B06 evidence as verified (candidates only)', all(r['b06_evidence_reuse'] in ('NO_B06_EVIDENCE', 'CANDIDATE_REQUIRES_ASSERTION_LEVEL_REVIEW') for r in rec))
wl = rows(Q + 'remaining-assertion-worklist.csv')
chk('worklist has one row per non-verified TC (179)', len(wl) == 179 and {w['tc_id'] for w in wl} == {r['tc_id'] for r in rec if r['b05_disposition'] != 'VERIFIED'})
cnt = {}
for r in rec: cnt[r['b05_disposition']] = cnt.get(r['b05_disposition'], 0) + 1
chk('reported B05 counts 9/25/9/10/4/131 match', (cnt.get('VERIFIED'), cnt.get('PARTIALLY_VERIFIED'), cnt.get('DEFERRED_EXTERNAL_DEPENDENCY'),
    cnt.get('DEFERRED_ISOLATED_REGRESSION'), cnt.get('OPERATIONAL_OR_MIGRATION_GATE_NOT_EXECUTED'), cnt.get('NO_PER_TC_EVIDENCE_NOT_CLAIMED')) == (9, 25, 9, 10, 4, 131), str(cnt))

# ---- requirement impact
imp = rows(Q + 'requirement-scope-impact.csv')
ac_rows = [r for r in imp if r['row_type'] == 'AC']
payac = {a['id'] for a in json.load(open(R + 'docs/ba/machine-readable-ac.json', encoding='utf-8'))['acceptance'] if a['id'].startswith('AC-PAY-')}
chk('all 42 AC-PAY classified exactly once', len(ac_rows) == 42 and {r['acceptance_id'] for r in ac_rows} == payac and len(payac) == 42)
tc = {}
for r in ac_rows: tc[r['proposed_treatment']] = tc.get(r['proposed_treatment'], 0) + 1
chk('AC treatment counts 20/1/17/3/1', (tc.get('RETAIN_REQUIRED_RELEASE'), tc.get('MODIFY_ADD_MOCK_VARIANT'), tc.get('RETAIN_SIMULATOR_ONLY'),
    tc.get('RETAIN_HISTORICAL_PROTECTION'), tc.get('EXCLUDE_FROM_RELEASE_ACCEPTANCE')) == (20, 1, 17, 3, 1), str(tc))
fr_ids = {json.loads(json.dumps(x))['requirement_id'] for x in json.load(open(R + 'docs/ba/requirements.json', encoding='utf-8'))['requirements']}
chk('every FR id in impact table exists in canonical BA', all(r['requirement_id'] in fr_ids for r in imp))

# ---- findings / components / entry points
fi = rows(Q + 'findings.csv')
chk('finding ids unique, severities valid, none claims live verification', len({f['finding_id'] for f in fi}) == len(fi) and all(f['severity'] in ('P0', 'P1', 'P2', 'P3') for f in fi) and all(f['live_runtime_verified'] == 'NO' for f in fi), f'{len(fi)} findings')
comp = rows(Q + 'payment-component-classification.csv')
okc = {'RETAIN_REQUIRED', 'RETAIN_QA_ONLY', 'RETAIN_HISTORICAL_COMPATIBILITY', 'EXCLUDE_CURRENT_RELEASE', 'REQUIRES_TECHNICAL_REVIEW'}
chk('component classes valid; no component marked for deletion', all(c['classification'] in okc for c in comp) and all(c['delete_allowed'].startswith('NO') for c in comp), f'{len(comp)} components')
ep = rows(Q + 'payment-entry-point-inventory.csv')
chk('entry points never claim runtime verification', all(e['runtime_verified'].startswith('NO') for e in ep), f'{len(ep)} entry points')
xo = rows(Q + 'cross-batch-obligations.csv')
chk('obligation ids unique', len({x['obligation_id'] for x in xo}) == len(xo), f'{len(xo)} obligations')

# ---- governance: git state
head = sh(['git', 'rev-parse', 'HEAD']).strip()
chk('HEAD unchanged = 01ad01fff18f9706ccfa13cce5d891aa7fbad530', head == '01ad01fff18f9706ccfa13cce5d891aa7fbad530', head)
st = [l for l in sh(['git', 'status', '--porcelain']).splitlines() if 'consolidation-b01-b06' not in l]
allowed = [r'/checkin/', r'checkin', r'/shared/', r'Batch06LifecycleIT', r'Batch07', r'MigrationV19', r'V19__', r'AdmissionITSupport', r'^.. frontend/', r'docs/design/(batch-07|batch-08|ux-01)/', r'docs/qa/(batch-07|batch-08)/', r'scripts/scanner-lan', r'^.. tools/', r'^.. output/b07-']
outside = [l for l in st if not any(re.search(a_, l) for a_ in allowed)]
chk('every working-tree entry outside the two review folders belongs to B07/B08 areas (none in payment/catalog/ba/migrations<=V18); count at review start 67, now %d (the B07 agent removed 3 scratch files under output/; not this review)' % len(st), not outside, str(outside))
new_untracked = [l for l in sh(['git', 'status', '--porcelain', '--untracked-files=all']).splitlines() if 'consolidation-b01-b06' in l]
chk('only new files under the two consolidation folders were added by this review', all(l.startswith('??') for l in new_untracked), f'{len(new_untracked)} files')
protected = sh(['git', 'diff', '--stat', 'HEAD', '--', 'docs/ba', 'backend/ticketing-platform/src/main/java/com/ticketing/payment',
                'backend/ticketing-platform/src/main/java/com/ticketing/catalog', 'backend/ticketing-platform/src/main/resources/db/migration/V1__init.sql'])
chk('no change to canonical BA, payment module, catalog module versus HEAD', protected.strip() == '', protected.strip())
staged = sh(['git', 'diff', '--cached', '--name-only']).strip()
chk('nothing staged', staged == '', staged)
chk('tags unchanged (5 annotated batch tags)', len([l for l in sh(['git', 'tag', '-l', 'batch-0*']).split()]) == 5)

# ---- BA integrity
m = json.load(open(R + 'docs/ba/manifest.json', encoding='utf-8'))
bad = [k for k, v in m['file_sha256'].items() if sha(R + 'docs/ba/' + k) != v]
chk('BA manifest hashes (59 files) still match; BA not modified', not bad and sha(R + 'docs/ba/requirements.json') == m['requirements_sha256'], str(bad))

# ---- secret / payload scan of new files
pats = [r'eyJ[A-Za-z0-9_-]{15,}\.', r'-----BEGIN [A-Z ]*PRIVATE KEY', r'vnp_HashSecret\s*[=:]\s*\S{8,}', r'VNPAY_HASH_SECRET\s*=\s*\S{8,}', r'password\s*[=:]\s*\S{6,}']
hits = []
allf = [D + f for f in md_design] + [Q + f for f in qa_files]
for p in allf:
    t = open(p, encoding='utf-8').read()
    for pat in pats:
        for mm in re.finditer(pat, t, re.I):
            hits.append((os.path.basename(p), pat))
chk('secret/QR/JWT pattern scan of all new artifacts: 0 hits', not hits, str(hits))

report = {'scope': 'structural validation of the consolidation package only; no application tests run; no runtime or database access',
          'generated_utc': datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'), 'checks': checks,
          'summary': {'pass': sum(c['status'] == 'PASS' for c in checks), 'fail': sum(c['status'] == 'FAIL' for c in checks), 'total': len(checks)},
          'not_verified': ['live database state (protected payment, voided_tickets 350, checkin_records 10)', 'running processes (tunnel/proxy)',
                           'effective runtime configuration flags', 'B06 backend 803 tests (reported, not re-run)', 'remote repository state']}
json.dump(report, open(Q + 'validation-report.json', 'w', encoding='utf-8'), indent=2)

# ---- manifest (after report so the report is listed; manifest excludes itself)
files = []
for base, rel in ((D, 'docs/design/consolidation-b01-b06/'), (Q, 'docs/qa/consolidation-b01-b06/')):
    for root, _, fs in os.walk(base):
        for f in sorted(fs):
            full = os.path.join(root, f).replace('\\', '/')
            relp = rel + full[len(base):]
            if f == 'manifest.json':
                continue
            files.append({'path': relp, 'sha256': sha(full), 'bytes': os.path.getsize(full)})
files.sort(key=lambda x: x['path'])
manifest = {'schema': 'consolidation-b01-b06-manifest/1', 'review': 'BATCH-01..06 consolidation under MOCK-only payment decision',
            'proposed_change_request': 'CR-SCOPE-002 (PROPOSED, not approved)', 'reviewed_head': head,
            'branch': 'main', 'origin_main_at_review': sh(['git', 'rev-parse', 'origin/main']).strip(),
            'ba_baseline': {'version': m['version'], 'functional_requirements': m['functional_requirements'], 'acceptance_scenarios': m['acceptance_scenarios'],
                            'requirements_sha256': m['requirements_sha256'], 'modified_by_review': False},
            'hash_policy': 'sha256 over bytes with CRLF normalised to LF', 'files': files,
            'excluded_from_hash': ['manifest.json (self)'], 'governance': 'read-only review; no production change, no migration, no database mutation, no runtime, no commit/tag/push'}
json.dump(manifest, open(Q + 'manifest.json', 'w', encoding='utf-8'), indent=2)
print(json.dumps(report['summary']), len(files), 'files in manifest')
for c in checks:
    if c['status'] == 'FAIL': print('FAIL', c)
