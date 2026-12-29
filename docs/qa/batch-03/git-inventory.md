# Git working-tree inventory (BATCH-03 final closure)

Nothing is staged, committed or pushed; work is directly on `main` (baseline `e9d5445`, tag `batch-02-v1.0`). Counts come from `git status --short --untracked-files=all` after the narrow `.gitignore` re-includes below.

| Area | State | Files |
|---|---|---|
| backend/ticketing-platform | modified | 1 |
| backend/ticketing-platform/scripts | untracked | 4 |
| backend/ticketing-platform/src/main | modified | 43 |
| backend/ticketing-platform/src/main | untracked | 17 |
| backend/ticketing-platform/src/test | modified | 19 |
| backend/ticketing-platform/src/test | untracked | 15 |
| docs/api | modified | 1 |
| docs/ba | deleted | 6 |
| docs/ba | modified | 4 |
| docs/ba | untracked | 6 |
| docs/design/batch-03 | untracked | 81 |
| docs/qa/batch-03 | untracked | 18 |
| frontend | modified | 2 |
| frontend | untracked | 1 |
| frontend/src | modified | 15 |
| frontend/src | untracked | 2 |
| frontend/tests | modified | 9 |
| frontend/tests | untracked | 4 |
| output/system-audit/ba-v2.1/remediation/BATCH-03 | untracked | 2 |
| output/system-audit/ba-v2.1/remediation/BATCH-03/evidence | untracked | 64 |
| output/system-audit/ba-v2.1/remediation/BATCH-03/tools | untracked | 5 |
| repository root | modified | 3 |
| scripts | modified | 1 |
| scripts | untracked | 1 |

Total entries: 324.

## `.gitignore` exceptions added (narrow)

- `.gitignore`: re-includes `output/system-audit/ba-v2.1/remediation/BATCH-03/` — `*.md`, `progress.json`, `tools/*.py`, `evidence/*.json|*.md|*.csv`, the sub-folders `ba-integrity/`, `dataset/`, `migration/`, `preflight/`, `contention/` and `screenshots/` (`*.png`, `screenshot-manifest.json`, `index.html`). Everything else under it stays ignored (`*.log` rule still applies: apply logs, runtime logs, traces, dumps).
- `frontend/.gitignore`: re-includes `playwright.batch03.config.mjs`, `tests/batch03-web.live.spec.mjs`, `tests/helpers/batch03Live.mjs`, `tests/eventManagement.test.mjs`, `tests/eventPresentation.test.mjs`. `tests/helpers/*` otherwise stays ignored.
- Unchanged and still ignored: `.env`, keys (`*.pem`), database dumps, `output/local-runtime/`, `output/standard-dataset/`, raw AI image sources (`assets/incoming/*.png`), the procedural placeholder set, `node_modules`, `target`, traces and runtime logs.
- A scan of the newly trackable text files for the `.env` secret values (seed/object-storage passwords and keys) and for JWT-shaped strings found no hits.
- Reproducible seed assets: the 60 curated 1600×900 banners in `docs/design/batch-03/standard-dataset-v2/assets/banners/` are not ignored (60/60 match the manifest SHA-256), together with the roster, `banner-map.tsv`, `image-prompts.tsv` and `banner-specs.tsv`.

## Other notes

- `docs/ba/codex-handoff/` shows as deleted and `docs/ba/ai-handoff/` as untracked: the legitimate rename (6 files byte-identical, verified by SHA-256); `ba-reconciliation.patch` was applied (paths in `manifest.json`, `README.md`, `validate_baseline.py` only). `docs/ba/validation-report.json` is rewritten by the BA validator when run.
- `backend/identity-service`: no modified or untracked files (identical to HEAD), so the earlier 38-test Identity verification is reused.
