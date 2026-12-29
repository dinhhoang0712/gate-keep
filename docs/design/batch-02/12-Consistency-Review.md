# GROUP-F and Final Design Consistency Review

## Approved baseline and scope

This review records BATCH-02 final design approval against BA v2.1.1.
Canonical baseline contains 70 FR and 277 AC. BATCH-02 test design contains
77 detailed cases: the original 67 IDs are preserved and 10 CR-IDN-001/002
cases are added. The QA trace contains 60 scoped AC rows (the original 50 plus
10 approved additions); every detailed case remains `NOT_RUN`.

## Final decisions

- CR-IDN-001 establishes ordinary five-failure lockout, conditional ADMIN
  lockout, fixed final-ADMIN 15-minute password throttle, 429 Retry-After,
  deterministic expiry/reset, no extension, no attacker-triggered session
  revocation, shared invariant serialization and documented residual DoS risk.
- CR-IDN-002 counts password and full-name Unicode code points as specified;
  email contract is unchanged.
- ADR-01..03 use the private current-authority endpoint, independently
  validated JWT and separate service credential, no cache/stale fallback,
  bounded timeout, 401/403/503 mapping and explicit race boundary.
- ADR-04..07 use one PostgreSQL guard for every ADMIN-count-reducing mutation,
  consistent lock order, atomic success audit, separate sanitized security
  events, atomic token consumption, and no outer user lock around
  `REQUIRES_NEW`.
- ADR-11 replaces the SHA-256-prehash/BCrypt design with Argon2id and legacy
  BCrypt verification/upgrade, explicit scheme marker, safe legacy boundary,
  reset recovery, encoded-column inspection, benchmark and rollback support.
- ADR-09/10/12/13 approve six-field self profile, page 0/size 20/max 100 with
  clamp and stable sort, flow-specific token errors, and reliable local logout.
- WP-08A is in BATCH-02; WP-08B and history portions of AC-PAY-09-01 depend on
  BATCH-05's durable alert/disposition source contract.

## Consistency and execution truth

- BA validator is the canonical document/integrity gate; no full BATCH-01
  rerun was performed.
- Resolved Identity dependency tree: Spring Boot 3.3.10 / Spring Security
  6.3.8. Recommended target: Boot 4.2.0 with the Boot-managed Security 7.2.0
  line, subject to major-version compatibility review.
- BATCH-02 source implementation and V4/V5 Flyway migrations have been applied
  in the isolated and main Identity databases. Identity, Ticketing and Web
  source verification has been executed.
- Deployment dependencies remain: TLS and route isolation, provisioned and
  rotatable service credential, measured authority latency/capacity,
  PostgreSQL 16 concurrency verification, Argon2id throughput/concurrency and
  stored-column capacity check, compatible rollback reader, BATCH-05 source
  contract, and Web/Mobile runtime test environments.
- All implementation tasks remain `NOT_STARTED`; all planned cases remain
  `NOT_RUN`. Next step is `IMPLEMENTATION-00`.

## Supplementary QA traceability verification

After the controlled BA v2.1.1 revision, a focused QA consistency check found
and corrected missing/misplaced case links in the scoped trace, one JSON/CSV
title mismatch, and two omitted automation-backlog references. No test cases
were added or removed. The reconciled baseline remains 77 detailed Test Cases,
60 scoped ACs, and 70 FR / 277 AC in canonical BA v2.1.1 at SHA-256
`19f3ad2a90a410e93a017c5a9b1d27df50119d44ac776da35e530f23b6a5e401`.

Verification: every detailed case occurs exactly once in the traceability
column and matches its declared FR, AC, and parent planned TC; every scoped AC
has at least one matching case. JSON and CSV projections align. The task
register contains the reviewed supplemental cases, and automation backlog
references the cases selected for automation. All cases remain `NOT_RUN`;
Quality Gates require recorded evidence for every mandatory AC clause before
`PASS` and prohibit `PASS` while an affecting dependency remains unresolved.
Supplementary QA document consistency: `PASS`.
