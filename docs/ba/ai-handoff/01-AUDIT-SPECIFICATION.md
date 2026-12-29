# Codex handoff — Requirements-driven audit specification

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Goal and non-goals
Perform a read-only system gap audit of the actual current repository against the decided BA v2.2.0. Audit DB migrations/schema, BE services/security/event/transactions, REST API DTO/validation/errors, Web screens and integration, Mobile routes/native/offline, test/CI evidence, external provider dependencies. Do not edit production code, migrations, dependencies, BA or tests during phase A; do not run real payments or destructive commands. Follow repo AGENTS.md and CONTRIBUTING.md. No attempt to influence grading. Audit findings may be written in a separate output directory only if requested; preserve source and local changes.

## Inputs / precedence
1. `docs/ba/00-Baseline-Control.md`, `20-Policy-Decisions.md`, `requirements.json` (canonical).
2. FSD, acceptance, data/screens, state/decision tables, RTM/quality protocols. Read historical evidence only for what it supports.
3. Current repository source and actual `git rev-parse HEAD`, branch, dirty status; compare to source snapshot. Do not assume snapshot is current. Inspect DTO/controller/service/repository/migration/consumer/client hooks/routes/test assertions and actual CI logs as appropriate.

## Per requirement workflow
For every FR and applicable layer, record exact path:line/symbol and behavior; inspect related AC and policies. Mark N/A only with reason, not because code is absent. Each acceptance criterion gets planned test mapping and evidence status. For DB verify invariants/transaction boundaries and existing migrations; for BE authorization/state transitions; for API fields/status/errors; for Web/Mobile route/action/state/error flow and actual API integration; for QA inspect assertion, fixture, and whether execution ran on this build. Test class name or UI presence alone is not proof.

## Status vocabulary
| Status | Rule |
|---|---|
| COMPLETE_VERIFIED | target behavior observed/tested with exact evidence for this layer/AC at audited SHA |
| IMPLEMENTED_UNVERIFIED | source appears to implement target, no sufficient execution evidence |
| PARTIAL | subset of required behavior present |
| MISSING | searched relevant locations and no necessary implementation found |
| DEFECTIVE | concrete contradiction with target or reproduced wrong behavior |
| CONFLICT | internal source/contract ambiguity blocks reliable conclusion; cite both sides |
| BLOCKED | environment/external dependency prevents audit/verification; record reason |
| NOT_APPLICABLE | layer not required or not applicable with explicit explanation |
| UNKNOWN | insufficient evidence, do not guess |

Aggregate feature COMPLETE_VERIFIED only if every applicable layer and all AC have evidence, otherwise report mixed state and per-layer statuses, not averaged completeness. Inapplicable layers excluded from denominator. Distinguish static audit from test execution. Do not label UAT pass from CI only.

## Required outputs
`audit-manifest.json`: SHA, branch, dirty status, BA version/hash, date, tools/commands, scope, blockers. `gap-analysis.json`: row per FR/layer and per AC with evidence, gap, severity, proposed action, dependencies. `gap-analysis.md`: summary by domain/status, critical business risks, exact contradictions, unknowns. `test-mapping.csv`: AC/TC, existing test path/method/assertion, execution SHA/result/evidence or missing. `implementation-backlog.md`: prioritized smallest coherent vertical slices with dependencies, acceptance, DB→BE→API→Web/Mobile→QA plan, migration/backward compatibility risk. `baseline-conflicts.md`: true BA internal conflict and suggested CR; do not edit BA silently. Use template JSON in this folder, add rows dynamically from requirements; no fabricated actual results.

## Audit order
1. Identity/authorization → event visibility/schedule → inventory/cap/pricing → reserve/expiry/cancel.
2. Payment create/idempotency/provider verification/late settlement/refund → issuance/recovery → ticket transfer/void.
3. Device authorization, QR verification, server entry limit, replay, offline queue, event cancellation.
4. Coupon/waitlist/guest, notification, reports/analytics; Web/Mobile parity and validation.
5. Cross-cutting NFR, error semantics, logs, data retention and CI/test evidence.

Prioritize monetary/inventory/authorization/check-in defects P0; classify P1 missing main workflows; P2 enhancements/UX but all 77 FR still in release (MOBILE layer deferred, CR-SCOPE-001). When a code path violates BA, report the difference, not rewrite BA to fit code. No code changes until audit results and implementation plan are accepted by user.
