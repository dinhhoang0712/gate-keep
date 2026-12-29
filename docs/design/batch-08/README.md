# BATCH-08 - Offline Check-in (Phase 01 parallel: audit, design, QA plan)

Status: **PHASE_01_COMPLETE_AWAITING_TECHNICAL_LEAD_REVIEW** (design review gate). Documentation-only: no production source, migration, database, Docker, runtime configuration, existing test source, dataset script or existing BATCH-07 artifact was modified. No test was run, no service was started, no database or Kafka was touched. Everything here is a **proposal**; nothing is self-approved.

Evidence labels: **SOURCE** (read from code or docs now), **RETAINED** (historical BATCH-06/07 evidence, not re-measured), **PROPOSAL** (design, not implemented), **RUNTIME** (none in this phase).

Implementation of BATCH-08 stays blocked until BATCH-07 is accepted and the post-B07 delta audit (doc 19) is done.

Index: 00 baseline - 01 requirements - 02 business rules - 03 current system audit - 04 offline authorization - 05 certificate - 06 offline QR verification - 07 PWA - 08 local storage - 09 scan queue - 10 synchronization - 11 conflicts - 12 financial safety (D-15) - 13 concurrency - 14 migration proposal - 15 API proposal - 16 scanner UX - 17 QA plan - 18 Dataset v7.0 - 19 BATCH-07 dependency register - 20 cross-batch obligations - 21 decisions - 22 work packages - `final-report-vi.md`.
Machine-readable: `docs/qa/batch-08/` (`manifest.json` lists SHA-256 of every artifact, `validation-report.json` is structural only).

## Phase 02 addendum (docs 23-30)
23 handoff audit/reuse matrix · 24 consistency ADR + conflict tables · 25 authority/crypto/clock ADRs · 26 PWA evaluation · 27 IndexedDB queue + multi-tab · 28 sync v2 + backend/DB/audit/financial · 29 threat model/PoC/QA/dataset · 30 work packages + new TL decisions. Status: awaiting TL review; nothing executed.
