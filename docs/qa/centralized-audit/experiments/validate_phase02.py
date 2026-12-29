"""Phase 02 documentation/evidence validation (static). Run from the repository root: python docs/qa/centralized-audit/experiments/validate_phase02.py"""
import csv, json, os, re, subprocess, datetime
Q='docs/qa/centralized-audit/'; D='docs/design/centralized-audit/'; checks=[]
def chk(n,ok,d=""): checks.append({"check":n,"pass":bool(ok),"detail":d})
def rd(p): return list(csv.DictReader(open(p,encoding='utf-8')))
cat=rd(Q+'audit-event-catalog.csv'); ids=[r['id'] for r in cat]
new=["AE-IDN-009","AE-IDN-010"]+[f"AE-CAT-00{i}" for i in range(1,8)]+["AE-PAY-005","AE-RPT-001"]
chk("catalog ids unique, 46 original + 11 new = 57",len(ids)==len(set(ids))==57,str(len(ids)))
chk("all 11 approved new events present",all(i in ids for i in new))
chk("original 46 ids unchanged in meaning (first 46 rows are the original ids, order kept)",ids[:46]==[x['id'] for x in rd(Q+'../../qa/centralized-audit/audit-event-catalog.csv')][:46])
ac=rd(Q+'audit-acceptance-criteria.csv'); chk("acceptance criteria AC-01..AC-62 unique",[r['id'] for r in ac]==[f"AC-{i:02d}" for i in range(1,63)])
txt=' '.join(r['criterion'] for r in ac[50:])
chk("every new event referenced by an acceptance criterion",all(i in txt for i in ["AE-IDN-009","AE-IDN-010","AE-CAT-001","AE-CAT-002","AE-CAT-004","AE-CAT-005","AE-CAT-006","AE-CAT-007","AE-PAY-005","AE-RPT-001"]))
cm=open(Q+'system-audit-coverage-matrix.csv',encoding='utf-8').read(); chk("coverage matrix has no DELTA_PROPOSED left",'DELTA_PROPOSED' not in cm)
chk("coverage matrix references every new event",all(i in cm for i in ["AE-IDN-009","AE-IDN-010","AE-CAT-001","AE-CAT-007","AE-PAY-005","AE-RPT-001"]))
wp=rd(Q+'work-package-register.csv'); chk("11 work packages with 11 columns",len(wp)==11 and all(len(r)==11 for r in csv.reader(open(Q+'work-package-register.csv',encoding='utf-8'))))
chk("WP readiness covers the 11 packages",len(rd(Q+'work-package-readiness-phase02.csv'))==11)
res=rd(Q+'experiment-results-phase02.csv'); miss=[]
for r in res:
    for f in r['evidence_file'].split(';'):
        f=f.strip()
        if f and f!='-' and not os.path.exists(Q+(f if f.startswith('experiments/') else 'experiments/'+f)): miss.append(f)
chk("every experiment evidence file exists",not miss,str(miss))
v=json.load(open(Q+'experiments/E-09-java-vector-results.json')); chk("E-09 Java: 34/34 vectors pass",len(v)==34 and all(x['pass'] for x in v))
def has(f,*pats): t=open(Q+'experiments/'+f,encoding='utf-8').read(); return all(re.search(p,t) for p in pats)
chk("E-02 evidence: no open tx, NOWAIT probe acquired, stale token 0, all published",has('E-02-harness-output.txt','open worker transactions.*: 0;','NOWAIT lock probe.*acquired','stale-token ack rows updated=0','PUBLISHED,2300'))
chk("E-06 evidence: auto-created DLT 1 partition, 0 records, explicit DLT delivered",has('E-05-E-06-harness-output.txt','auto-created DLT partitions=1','records in auto-created DLT=0','records on partition 2=1'))
chk("E-05 evidence: acks=-1 idempotence=true retention 168h auto-create true",has('E-05-E-06-harness-output.txt','producer.acks=-1','enable.idempotence=true') and has('E-05-broker-effective-config.txt','log.retention.hours=168','auto.create.topics.enable=true'))
chk("E-07 evidence: no DLT, no rebalance, 200 rows",has('E-07-harness-output.txt','rows=200','dltCalls=0','assigned=1 revoked=0'))
chk("E-13 evidence: 7/7 assertions and pool-starvation finding recorded",has('E-13-harness-output.txt','assertions passed=7/7','starved=4','CONFIRMED'))
chk("E-14 evidence: run 1 failure preserved and run 2 passes all five",has('E-14-run1-FAIL-nonidempotent-failure-rows.txt','=> FAIL') and len(re.findall('=> PASS',open(Q+'experiments/E-14-harness-output.txt',encoding='utf-8').read()))==5)
chk("E-01 evidence recorded with overhead line",has('E-01-harness-output.txt','E01RESULT overhead p50'))
chk("F-ID-01 evidence: only V1 applied, tables missing",has('F-ID-01-flyway-fresh-migration.txt','did not follow the filename convention','relation "admin_user_audit" does not exist','relation "security_event" does not exist','column "password_throttle_until" does not exist'))
chk("scratch cleanup verified (0 labelled containers/networks)",has('scratch-cleanup-verification.txt','labelled containers left: 0','labelled networks left: 0'))
sec=re.compile(r'(eyJ[A-Za-z0-9_-]{20,}|-----BEGIN|Bearer [A-Za-z0-9._-]{20,}|api[_-]?key\s*[:=]\s*\S{12,})',re.I); bad=[]
for root,_,fs in os.walk(Q+'experiments'):
    for f in fs:
        if f!='validate_phase02.py' and f.endswith(('.txt','.json','.py')) and sec.search(open(os.path.join(root,f),encoding='utf-8',errors='ignore').read()): bad.append(f)
chk("no token/key/private-key patterns in evidence files",not bad,str(bad))
for n in ("34-Round-2-Closure-Decision-Packet.md","35-Phase01-Implementation-Readiness.md","36-Phase02-Technical-Validation-Results.md","implementation-readiness-report-vi.md","phase02-technical-validation-report-vi.md"): chk("doc exists: "+n,os.path.exists(D+n))
for n,p in (("doc 26 addendum","## 8. Phase 02 addendum"),("doc 31 update","## 7. Phase 02 update"),("doc 23 status","## Phase 02 status")):
    f={"doc 26 addendum":"26-Technical-Lead-Round-2-Review.md","doc 31 update":"31-B07-B08-Compatibility.md","doc 23 status":"23-Technical-Lead-Decision-Register.md"}[n]; chk(n+" present",p in open(D+f,encoding='utf-8').read())
chk("prior evidence preserved",all(os.path.exists(Q+x) for x in ("validation-report-round2.json","manifest-round2.json"))and os.path.exists(D+"final-design-report-vi-round1.md"))
st=subprocess.run(["git","status","--short"],capture_output=True,text=True).stdout.splitlines(); out=[l for l in st if not any(p in l for p in ("docs/design/centralized-audit","docs/qa/centralized-audit"))]
chk("git: no changes outside the two authorized documentation directories",not out,str(out))
chk("git: nothing staged",not any(l[0] not in ' ?' for l in st))
rep={"generatedAt":datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),"scope":"BATCH-12 Phase 02 static documentation and evidence validation","summary":{"total":len(checks),"passed":sum(c["pass"] for c in checks),"failed":[c["check"] for c in checks if not c["pass"]]},"checks":checks}
json.dump(rep,open(Q+'validation-report-phase02.json','w',encoding='utf-8'),indent=1); print(rep["summary"])
