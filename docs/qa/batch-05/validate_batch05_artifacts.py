#!/usr/bin/env python3
"""BATCH-05 artifact validator.

Checks structure, traceability and cross-artifact consistency of the design-phase QA baseline.
It does NOT execute tests and never claims that any functionality passes: every case must be NOT_RUN.

Usage:  python docs/qa/batch-05/validate_batch05_artifacts.py   (run from the repository root)
Exit code 0 = consistent, 1 = at least one violation.
"""
import csv
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
QA = ROOT / "docs" / "qa" / "batch-05"
BA = ROOT / "docs" / "ba"
errors = []


def err(msg):
    errors.append(msg)


def jload(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def csv_rows(path):
    with open(path, encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


REQUIRED_TC = ["id", "fr", "ac", "classification", "level", "type", "title", "preconditions", "steps", "assertions",
               "expected", "evidence", "automation", "environment", "owning_wp", "dependencies", "status"]
REQUIRED_FINDING = ["id", "canonical_requirement", "affected_source", "observed_behavior", "expected_behavior",
                    "root_cause_or_hypothesis", "severity", "financial_impact", "security_impact", "reproduction_strategy",
                    "proposed_correction", "required_verification", "owning_batch", "evidence_kind"]

# ---- canonical sources (read only)
reqs = jload(BA / "requirements.json")["requirements"]
pay_frs = {r["requirement_id"]: r for r in reqs if r["requirement_id"].startswith("FR-PAY")}
acs = jload(BA / "machine-readable-ac.json")
acs = acs if isinstance(acs, list) else next(v for v in acs.values() if isinstance(v, list))
canon_ac = {a["id"]: a for a in acs if a["id"].startswith("AC-PAY")}
if len(pay_frs) != 10:
    err("canonical FR-PAY count is %d, expected 10" % len(pay_frs))
if len(canon_ac) != 42:
    err("canonical AC-PAY count is %d, expected 42" % len(canon_ac))
for fid, r in pay_frs.items():
    for ac in r["acceptance_ids"]:
        if ac not in canon_ac:
            err("%s lists %s which is not in machine-readable-ac.json" % (fid, ac))

# ---- test cases
data = jload(QA / "test-cases.json")
tcs = data["test_cases"]
ids = [t["id"] for t in tcs]
if len(ids) != len(set(ids)):
    err("duplicate test case ids")
if data.get("count") != len(tcs):
    err("test-cases.json count field differs from the number of cases")
by_id = {t["id"]: t for t in tcs}
wps = jload(QA / "implementation-tasks.json")
wp_ids = {w["id"] for w in wps["work_packages"]}
gate_ids = {g["id"] for g in wps["gates"]}
dec = jload(QA / "decision-register.json")
dec_ids = {d["id"] for d in dec["decisions"]}
oi_ids = {o["id"] for o in dec["open_items"]}
obl = jload(QA / "cross-batch-obligations.json")["obligations"]
obl_ids = {o["id"] for o in obl}
fnd = jload(QA / "findings.json")["findings"]
fnd_ids = {f["id"] for f in fnd}

covered_mandatory = defaultdict(list)
for t in tcs:
    for k in REQUIRED_TC:
        v = t.get(k)
        if v in (None, "", []):
            if k == "dependencies":
                continue
            err("%s: empty required field %s" % (t.get("id"), k))
    if t.get("status") != "NOT_RUN":
        err("%s: status is %s; design-only cases must be NOT_RUN" % (t["id"], t.get("status")))
    if t.get("classification") not in ("MANDATORY", "SUPPLEMENTARY"):
        err("%s: bad classification" % t["id"])
    if t.get("owning_wp") not in wp_ids:
        err("%s: unknown work package %s" % (t["id"], t.get("owning_wp")))
    if t["fr"] not in pay_frs:
        err("%s: unknown FR %s" % (t["id"], t["fr"]))
    for ac in t["ac"]:
        if ac not in canon_ac:
            err("%s: unknown AC %s" % (t["id"], ac))
        elif canon_ac[ac]["requirement_id"] != t["fr"] and not t["id"].startswith("SUP-"):
            err("%s: AC %s belongs to %s not %s" % (t["id"], ac, canon_ac[ac]["requirement_id"], t["fr"]))
        if t["classification"] == "MANDATORY":
            covered_mandatory[ac].append(t["id"])
    for d in t.get("decisions", []):
        if d not in dec_ids:
            err("%s: unknown decision %s" % (t["id"], d))
    for f in t.get("findings", []):
        if f not in fnd_ids:
            err("%s: unknown finding %s" % (t["id"], f))
    for dep in t.get("dependencies", []):
        if re.fullmatch(r"(TC-PAY-\d{2}-\d{2}|SUP-[A-Z]+-\d{2})", dep) and dep not in by_id:
            err("%s: dependency on missing case %s" % (t["id"], dep))
        elif dep.startswith("OI-") and dep not in oi_ids:
            err("%s: unknown open item %s" % (t["id"], dep))
        elif dep.startswith("XB-") and dep not in obl_ids:
            err("%s: unknown obligation %s" % (t["id"], dep))
        elif re.fullmatch(r"G\d", dep) and dep not in gate_ids:
            err("%s: unknown gate %s" % (t["id"], dep))

for ac in canon_ac:
    if not covered_mandatory.get(ac):
        err("%s has no MANDATORY test case" % ac)
# v1.1 rule: one-per-AC is retired; every mandatory case needs a basis, and every case needs a stage if mandatory
BASES = {"AC","FINANCIAL_INVARIANT","SECURITY_INVARIANT","CROSS_BATCH_OBLIGATION","SANDBOX_INTEGRATION","MIGRATION_PRESERVATION","REGRESSION_PRESERVATION"}
STAGES = {"IMPLEMENTATION","WEB_GATE","SANDBOX_GATE","MAIN_MIGRATION_GATE"}
for t in tcs:
    if t["classification"] == "MANDATORY":
        if t.get("mandatory_basis") not in BASES:
            err("%s: mandatory case lacks a valid mandatory_basis" % t["id"])
        if t.get("acceptance_stage") not in STAGES:
            err("%s: mandatory case lacks a valid acceptance_stage" % t["id"])
for oi in dec.get("open_items", []):
    if not oi.get("disposition") or not oi.get("category"):
        err("%s lacks disposition/category" % oi.get("id"))

# ---- CSV agreement
rows = csv_rows(QA / "test-cases.csv")
if [r["id"] for r in rows] != ids:
    err("test-cases.csv ids/order differ from test-cases.json")
for r, t in zip(rows, tcs):
    if r["status"] != t["status"] or r["owning_wp"] != t["owning_wp"] or r["fr"] != t["fr"]:
        err("%s: csv/json mismatch" % t["id"])
res = csv_rows(QA / "test-execution-results.csv")
if sorted(r["id"] for r in res) != sorted(ids):
    err("test-execution-results.csv does not cover exactly the inventory")
for r in res:
    if r["status"] != "NOT_RUN" or r["executed_at"] or r["evidence_path"]:
        err("%s: execution row claims execution evidence" % r["id"])
bl = csv_rows(QA / "test-automation-backlog.csv")
if sorted(r["id"] for r in bl) != sorted(ids):
    err("test-automation-backlog.csv does not cover exactly the inventory")

# ---- traceability
tr = csv_rows(QA / "requirements-test-traceability.csv")
tr_ac = {r["ac"] for r in tr}
if tr_ac != set(canon_ac):
    err("traceability ACs differ from canonical AC-PAY set: missing %s extra %s" % (sorted(set(canon_ac) - tr_ac), sorted(tr_ac - set(canon_ac))))
for r in tr:
    for col in ("mandatory_tc", "supplementary_tc"):
        for i in filter(None, r[col].split(";")):
            if i not in by_id:
                err("traceability references missing case %s" % i)
    if not r["mandatory_tc"]:
        err("traceability row %s lacks a mandatory case" % r["ac"])
    expected_m = sorted(t["id"] for t in tcs if r["ac"] in t["ac"] and t["classification"] == "MANDATORY")
    if sorted(filter(None, r["mandatory_tc"].split(";"))) != expected_m:
        err("traceability row %s disagrees with the inventory" % r["ac"])
    if r["verification_status"] != "NOT_RUN":
        err("traceability row %s is not NOT_RUN" % r["ac"])

# ---- findings
for f in fnd:
    for k in REQUIRED_FINDING:
        if f.get(k) in (None, ""):
            err("%s: empty finding field %s" % (f["id"], k))
    if f.get("reproduced_at_runtime") is not False:
        err("%s: static findings must not be marked as runtime reproduced" % f["id"])
    if not f.get("verification_tc"):
        err("%s: no verification test case" % f["id"])
    for i in f.get("verification_tc", []):
        if i not in by_id:
            err("%s: verification case %s missing" % (f["id"], i))
want = {"F-%02d" % n for n in range(1, 19)}
if not want <= fnd_ids:
    err("findings F-01..F-18 not all preserved: missing %s" % sorted(want - fnd_ids))

# ---- obligations
for o in obl:
    if o["work_package"] != "-" and o["work_package"] not in wp_ids:
        err("obligation %s: unknown work package" % o["id"])
    if o["primary_tc"] not in by_id:
        err("obligation %s: primary test %s missing" % (o["id"], o["primary_tc"]))
for need in ["XB-02", "XB-03", "XB-07", "XB-11", "XB-19", "R03-16", "F04-22", "F04-23", "F04-26", "WEB04-19", "WP-08B", "FR-PAY-09", "XB-16", "XB-18"]:
    if need not in obl_ids:
        err("mandatory inherited obligation %s missing" % need)
for oid in ("XB-16", "XB-18"):
    o = next((x for x in obl if x["id"] == oid), None)
    if o and o["status"] != "CLOSED_VERIFIED":
        err("%s must stay CLOSED_VERIFIED" % oid)

# ---- decisions / work packages / dependency graph
for n in range(1, 15):
    if "D-%02d" % n not in dec_ids:
        err("decision D-%02d missing" % n)
for need in ["WP05-00", "WP05-QA0"] + ["WP05-%02d" % n for n in range(1, 11)]:
    if need not in wp_ids:
        err("work package %s missing" % need)
graph = {w["id"]: w["depends_on"] for w in wps["work_packages"]}
for k, v in graph.items():
    for d in v:
        if d not in graph:
            err("%s depends on unknown %s" % (k, d))
state = {}


def visit(n, path):
    if state.get(n) == 2:
        return
    if state.get(n) == 1:
        err("dependency cycle: %s" % " -> ".join(path + [n]))
        return
    state[n] = 1
    for d in graph.get(n, []):
        visit(d, path + [n])
    state[n] = 2


for n in graph:
    visit(n, [])
for w in wps["work_packages"]:
    if w["gate"] not in gate_ids:
        err("%s: unknown gate" % w["id"])
    for i in w["test_cases"]:
        if i not in by_id:
            err("%s lists missing case %s" % (w["id"], i))
used_wp = {t["owning_wp"] for t in tcs}
for need in wp_ids - {"WP05-00", "WP05-09", "WP05-06"}:
    pass

# ---- canonical content untouched (informational read-only check)
migs = sorted(p.name for p in (ROOT / "backend/ticketing-platform/src/main/resources/db/migration").glob("V*.sql"))
# During implementation exactly one new migration is authorised: V17__payment_reconciliation_and_financial_cases.sql (V1..V16 untouched).
v17 = [m for m in migs if m.startswith("V17__")]
if not any(m.startswith("V16__") for m in migs) or any(m.startswith(("V18__", "V19__")) for m in migs) \
        or (v17 and v17 != ["V17__payment_reconciliation_and_financial_cases.sql"]):
    err("migration history must be V1..V16 plus only the authorised V17: %s" % migs[-3:])

mand = sum(1 for t in tcs if t["classification"] == "MANDATORY")
print("FR-PAY: %d  AC-PAY: %d  test cases: %d (mandatory %d, supplementary %d)  findings: %d  decisions: %d  work packages: %d" % (
    len(pay_frs), len(canon_ac), len(tcs), mand, len(tcs) - mand, len(fnd), len(dec_ids), len(wp_ids)))
print("All cases NOT_RUN: %s" % all(t["status"] == "NOT_RUN" for t in tcs))
if errors:
    print("VALIDATION FAILED (%d):" % len(errors))
    for e in errors:
        print(" - " + e)
    sys.exit(1)
print("VALIDATION PASSED: artifacts are consistent. This is a consistency check only; no functionality was executed or verified.")
