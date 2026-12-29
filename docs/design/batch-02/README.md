# BATCH-02 Technical Design

## Scope and status

This design set is based on BA v2.1.1 at canonical requirements SHA-256
`19f3ad2a90a410e93a017c5a9b1d27df50119d44ac776da35e530f23b6a5e401`.
GROUP-0 through GROUP-F are complete: audit artifact reconciliation, WP-01
through WP-08 technical designs, detailed tests for all 60 scoped acceptance criteria,
traceability/quality gates, and consistency review. No application behavior in
these documents is implemented.

## Documents

- [Architecture design](01-Architecture-Design.md): cross-service boundary,
  request flow, and shared design decisions.
- [Current authority design](02-Current-Authority-Design.md): WP-01 / GAP-IDN-012.
- [ADMIN integrity and audit design](03-Admin-Integrity-Audit-Design.md):
  WP-02 / GAP-IDN-011.
- [Token lifecycle design](04-Token-Lifecycle-Design.md): WP-03 /
  GAP-IDN-003/006/009.
- [Account lockout design](05-Account-Lockout-Design.md): WP-04 /
  GAP-IDN-002.
- [Validation and API contract design](06-Validation-API-Contract-Design.md):
  WP-05 / GAP-IDN-001/004/007/008.
- [Profile, pagination, and Web/Mobile design](07-Web-Mobile-Design.md):
  WP-06/WP-07 / GAP-IDN-005/010/013.
- [Payment ADMIN dependency](08-Payment-Admin-Dependency.md): WP-08 /
  GAP-PAY-001.
- [Database migration plan](09-Database-Migration-Plan.md).
- [Implementation plan](10-Implementation-Plan.md).
- [ADR register](11-ADR-Register.md).
- [Consistency review](12-Consistency-Review.md).
- [Implementation task register](implementation-tasks.json): GROUP-A through GROUP-C
  task breakdown and links to FR, AC, findings, and planned verification.
- GROUP-0 corrections and baseline observations:
  [audit artifact corrections](https://github.com/SE2026-30-2/reliable-event-ticketing/tree/038e6ac/output/system-audit/ba-v2.1/remediation/BATCH-02/audit-artifact-corrections.md).

## Status semantics

Design artifacts are proposals. Every implementation task and planned test is
unstarted. Existing audit verification states remain unchanged; design work
does not convert any acceptance criterion to verified.
