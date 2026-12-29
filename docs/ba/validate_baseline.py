#!/usr/bin/env python3
"""Validate BA baseline structure and integrity; this does not execute application tests."""

from pathlib import Path
import csv
import hashlib
import json
import re
import sys


BASELINE_DIR = Path(__file__).resolve().parent
REPORT_PATH = BASELINE_DIR / "validation-report.json"


def read_json(name):
    return json.loads((BASELINE_DIR / name).read_text(encoding="utf-8"))


def normalized_text_bytes(path):
    """Read UTF-8 text and normalize CRLF only; preserve all other characters."""
    with path.open("r", encoding="utf-8", newline="") as source:
        text = source.read()
    return text.replace("\r\n", "\n").encode("utf-8")


def normalized_sha256(path):
    return hashlib.sha256(normalized_text_bytes(path)).hexdigest()


requirements = read_json("requirements.json")
functional_requirements = requirements["requirements"]
acceptance_criteria = [
    dict(requirement_id=fr["requirement_id"], **acceptance)
    for fr in functional_requirements
    for acceptance in fr["acceptance"]
]
checks = []


def check(name, condition, details=""):
    checks.append(
        {
            "check": name,
            "status": "PASS" if condition else "FAIL",
            "details": details,
        }
    )
    if not condition:
        print(f"FAIL: {name}", file=sys.stderr)


fr_ids = [fr["requirement_id"] for fr in functional_requirements]
ac_ids = [acceptance["id"] for acceptance in acceptance_criteria]
test_ids = [acceptance["test_id"] for acceptance in acceptance_criteria]
policy_ids = [decision["id"] for decision in requirements["policy_decisions"]]
nfr_ids = [attribute["id"] for attribute in requirements["quality_attributes"]]

check(
    "77 unique FR and Feature IDs",
    len(fr_ids) == len(set(fr_ids)) == 77
    and len({fr["feature_id"] for fr in functional_requirements}) == 77,
)
check("17 domains", len({fr["domain"] for fr in functional_requirements}) == 17)
check(
    "18 unique policy IDs and valid FR references",
    len(policy_ids) == len(set(policy_ids)) == 18
    and all(
        fr["policy_ids"] and set(fr["policy_ids"]) <= set(policy_ids)
        for fr in functional_requirements
    ),
)
check("12 unique NFR IDs", len(nfr_ids) == len(set(nfr_ids)) == 12)
ac_count = len(acceptance_criteria)
check(
    "Dynamic acceptance and test ID uniqueness",
    ac_count > 0
    and len(ac_ids) == len(set(ac_ids)) == len(test_ids) == len(set(test_ids)) == ac_count,
)
check(
    "Every FR maps to BO, story, and nonempty GWT cases",
    all(
        re.fullmatch(r"BO-0[1-8]", fr["outcome"])
        and fr["story_id"] == "US-" + fr["requirement_id"][3:]
        and len(fr["acceptance"]) >= 3
        and all(
            all(acceptance[key].strip() for key in ("given", "when", "then"))
            for acceptance in fr["acceptance"]
        )
        for fr in functional_requirements
    ),
)
check(
    "Stable suffix chain",
    all(
        fr["feature_id"] == "FEAT-" + fr["requirement_id"][3:]
        and fr["acceptance_ids"] == [a["id"] for a in fr["acceptance"]]
        and all(
            a["id"] == f"AC-{fr['requirement_id'][3:]}-{index:02}"
            and a["test_id"] == a["id"].replace("AC-", "TC-", 1)
            for index, a in enumerate(fr["acceptance"], 1)
        )
        for fr in functional_requirements
    ),
)
check(
    "Only delegated decisions and no false implementation or test status",
    requirements["status"] == "DECIDED_FOR_COURSE_SCOPE"
    and all(
        fr["approval"] == "DECIDED_FOR_COURSE_SCOPE"
        and fr["implementation"] == "UNKNOWN"
        and fr["verification"] == "NOT_RUN"
        for fr in functional_requirements
    )
    and all(a["result"] == "NOT_RUN" for a in acceptance_criteria),
)

feature_projection = read_json("features.json")["features"]
check(
    "Feature projection matches canonical",
    len(feature_projection) == len(functional_requirements)
    and all(
        all(value == fr[key] for key, value in feature.items())
        for feature, fr in zip(feature_projection, functional_requirements)
    ),
)
check(
    "AC JSON projection matches canonical",
    read_json("machine-readable-ac.json")["acceptance"] == acceptance_criteria,
)

with (BASELINE_DIR / "requirements-traceability.csv").open(
    encoding="utf-8-sig", newline=""
) as csv_file:
    traceability = list(csv.DictReader(csv_file))
check(
    "RTM rows with exact ordered FR/AC/TC mapping",
    len(traceability) == ac_count
    and [
        (row["requirement"], row["acceptance"], row["planned_test"])
        for row in traceability
    ]
    == [
        (fr["requirement_id"], a["id"], a["test_id"])
        for fr in functional_requirements
        for a in fr["acceptance"]
    ],
)
check(
    "RTM evidence and status truthfulness",
    all(
        row["source_snapshot"] == requirements["source_snapshot"]
        and row["implementation_status"] == "UNKNOWN"
        and row["verification_status"] == "NOT_RUN"
        and not row["evidence"]
        for row in traceability
    ),
)


def escape_markdown(value):
    return str(value).replace("|", "\\|").replace("\n", "<br>")


def read_utf8(name):
    return (BASELINE_DIR / name).read_text(encoding="utf-8")


acceptance_markdown = read_utf8("06-Acceptance.md")
srs_markdown = read_utf8("03-SRS.md")


def acceptance_row(acceptance):
    fields = [
        acceptance["id"] + " / " + acceptance["test_id"],
        acceptance["given"],
        acceptance["when"],
        acceptance["then"],
    ]
    return "| " + " | ".join(map(escape_markdown, fields)) + " |"


check(
    "All exact canonical acceptance rows in Markdown AC pack",
    all(acceptance_row(a) in acceptance_markdown for a in acceptance_criteria),
)
check(
    "All exact canonical behavior and AC rows in FSD",
    all(
        escape_markdown(fr["normative_behavior"])
        in read_utf8(f"functional/{fr['domain']}.md")
        and all(
            acceptance_row(a) in read_utf8(f"functional/{fr['domain']}.md")
            for a in fr["acceptance"]
        )
        for fr in functional_requirements
    ),
)
check(
    "All canonical normative behavior in SRS",
    all(
        escape_markdown(fr["normative_behavior"]) in srs_markdown
        for fr in functional_requirements
    ),
)
policy_markdown = read_utf8("20-Policy-Decisions.md")
check(
    "All exact canonical policy decisions in decision log",
    all(
        escape_markdown(decision["decision"]) in policy_markdown
        for decision in requirements["policy_decisions"]
    ),
)

check("33 unique business rules", len({r["id"] for r in read_json("business-rules.json")["rules"]}) == 33)
gap_template = read_json("ai-handoff/gap-analysis-template.json")
layer_set = {"DB", "BE", "API", "WEB", "MOBILE", "QA"}
check(
    "462 exact FR/layer skeleton rows, all UNKNOWN",
    len(gap_template["rows"]) == 462
    and {
        (row["requirement_id"], row["layer"]) for row in gap_template["rows"]
    }
    == {(fr_id, layer) for fr_id in fr_ids for layer in layer_set}
    and all(
        row["status"] == "UNKNOWN" and not row["evidence"]
        for row in gap_template["rows"]
    ),
)
check(
    "Dynamic AC and 12 NFR audit template NOT_RUN",
    len(gap_template["acceptance"]) == ac_count
    and {row["acceptance_id"] for row in gap_template["acceptance"]} == set(ac_ids)
    and all(row["verification"] == "NOT_RUN" for row in gap_template["acceptance"])
    and {row["id"] for row in gap_template["quality_attributes"]} == set(nfr_ids)
    and all(
        row["verification"] == "NOT_RUN"
        for row in gap_template["quality_attributes"]
    ),
)
check(
    "Layer applicability defined",
    all(
        fr["applicable_layers"]
        and set(fr["applicable_layers"]) <= layer_set
        and "QA" in fr["applicable_layers"]
        for fr in functional_requirements
    ),
)

status_register = read_json("implementation-status.json")["requirements"]
check(
    "Implementation status register covers every FR with existing evidence",
    [row["requirement_id"] for row in status_register] == fr_ids
    and all(
        (BASELINE_DIR.parent.parent / path).is_file()
        for row in status_register
        for path in row["code_evidence"] + row["automated_tests"]
    ),
)

missing_links = []
for markdown_path in BASELINE_DIR.rglob("*.md"):
    text = markdown_path.read_text(encoding="utf-8")
    for target in re.findall(r"\]\(([^)]+)\)", text):
        if target.startswith(("http://", "https://", "#", "mailto:")):
            continue
        target_path = target.split("#", 1)[0]
        if target_path and not (markdown_path.parent / target_path).exists():
            missing_links.append(f"{markdown_path.relative_to(BASELINE_DIR)}: {target_path}")
check("Local Markdown links resolve", not missing_links)

schema_status = "SKIPPED"
schema_details = "jsonschema package is unavailable (ModuleNotFoundError)."
try:
    import jsonschema
except ImportError:
    pass
else:
    try:
        jsonschema.validate(
            gap_template, read_json("ai-handoff/gap-analysis.schema.json")
        )
    except Exception as error:  # schema errors should be visible as a failed check
        schema_status = "FAIL"
        schema_details = f"{type(error).__name__}: {error}"
        check("Gap JSON Schema validation", False, schema_details)
    else:
        schema_status = "PASS"
        schema_details = "Template validates against the checked-in JSON Schema."
        check("Gap JSON Schema validation", True, schema_details)
if schema_status == "SKIPPED":
    checks.append(
        {
            "check": "Gap JSON Schema validation",
            "status": "SKIPPED",
            "details": schema_details,
        }
    )

manifest = read_json("manifest.json")
integrity = manifest.get("integrity", {})
excluded_files = set(integrity.get("excluded_files", []))
all_files = {
    path.relative_to(BASELINE_DIR).as_posix()
    for path in BASELINE_DIR.rglob("*")
    if path.is_file()
}
hash_entries = set(manifest.get("file_sha256", {}))
check(
    "Manifest counts match canonical",
    manifest["functional_requirements"] == len(functional_requirements)
    and manifest["acceptance_scenarios"] == len(acceptance_criteria)
    and manifest["policy_decisions"] == len(policy_ids)
    and manifest["quality_attributes"] == len(nfr_ids)
    and manifest["traceability_rows"] == len(traceability)
    and manifest["business_rules"] == len(read_json("business-rules.json")["rules"]),
)
check(
    "Canonical SHA-256 matches manifest",
    manifest["requirements_sha256"] == normalized_sha256(BASELINE_DIR / "requirements.json"),
)
check(
    "Manifest file count and explicit exclusions",
    manifest["files"] == len(all_files)
    and excluded_files == {"manifest.json", "validation-report.json"}
    and hash_entries == all_files - excluded_files,
)
hashes_match = all(
    (BASELINE_DIR / name).is_file()
    and normalized_sha256(BASELINE_DIR / name) == expected
    for name, expected in manifest.get("file_sha256", {}).items()
)
check("Manifest file hashes", hashes_match)

passed = sum(item["status"] == "PASS" for item in checks)
failed = sum(item["status"] == "FAIL" for item in checks)
skipped = sum(item["status"] == "SKIPPED" for item in checks)
result = "FAIL" if failed else ("PASS_WITH_SKIPS" if skipped else "PASS")
report = {
    "scope": "BA structural and integrity validation only; no application tests",
    "integrity_patch_version": manifest.get("integrity_patch_version"),
    "hash_policy": integrity.get("text_hash_policy"),
    "checks": checks,
    "passed": passed,
    "failed": failed,
    "skipped": skipped,
    "total": len(checks),
    "schema_validation": {
        "status": schema_status,
        "details": schema_details,
    },
    "result": result,
}
REPORT_PATH.write_text(
    json.dumps(report, ensure_ascii=False, indent=2) + "\n",
    encoding="utf-8",
    newline="\n",
)
print(json.dumps(report, ensure_ascii=True, indent=2))
sys.exit(1 if failed else 0)
