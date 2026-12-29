# BA-28 — Change history

## BA v2.1 — 09/12/2026

**Authority:** delegated BA Lead for course scope. The approval is a business decision; it does not establish implementation, test execution, provider capabilities or UAT.

### Revision inputs

- Business baseline before revision: v2.0; tooling portability patch 2.0.1 retained.
- BATCH-01 completed at repository commit `641bdd8592b9f245e797a012e4dbda94439193e2`.
- The original BATCH-01 finding set is 16 IDs: BAQ-001..004 and BAQ-006..017. BAQ-005 is absent and remains unused.
- Severity from the preserved finding register: MEDIUM BAQ-001, BAQ-007, BAQ-009, BAQ-015; the other 12 are LOW, including BAQ-013.
- BAQ-018 is an additional decision/finding recorded by the BA Lead for integer bundle remainder allocation; it was not part of the original 16.

### Approved semantic changes

BA v2.1 resolves all findings using `output/system-audit/ba-v2.0/batches/BA-REVISION-2.1/ba-decision-register.md`:

- Identity/admin: unverified ACTIVE login and recovery; deterministic logout/reset semantics; separate last-admin, current-authority and concurrency oracles.
- Event/reservation: explicit event actors and deterministic reservation validation precedence; separate quota, coupon and owner identity outcomes.
- Payments: durable unresolved alerts and ADMIN follow-up, bounded late checks, late callback handling at any time, evidence-backed disposition and non-fabricated financial states.
- Tickets/devices/offline: authorized ADMIN resend to stored `holderEmail`; explicit device registration/listing statuses; one designated offline admission device per event and safe replacement constraints.
- Coupon/waitlist/guest: independent accounting/lifecycle cases and all-or-none guest rejection behavior.
- Bundle allocation: integer-only stable remainder distribution, exact sum preservation.

No FR was removed or renumbered. Existing AC IDs are retained where their behavior remains applicable; additional scenarios use new stable AC/TC suffixes. Every AC remains `NOT_RUN`; every FR remains `implementation=UNKNOWN`, `verification=NOT_RUN`.

### Integrity and portability

Validator patch 2.0.1 is retained. The validator now derives AC/RTM/template counts from canonical requirements rather than assuming exactly 210 scenarios. It still enforces uniqueness, ordered mappings, projection equality, no false verification, manifest exclusions and normalized UTF-8 SHA-256 integrity.

The v2.0 manifest/checkpoint hash (`8f710f…02aa0`) did not match the actual pre-revision `requirements.json` in the checked-out repository. Revision group A recorded the actual normalized hash (`331b5969b2bb6cf73475d32dc28eaa3d3ac5e0a4fd9a65007a1c4c1a36d5860c`); v2.1 manifest hashes are regenerated from the actual approved files.

## BA v2.1.1 — 10/12/2026

**Authority:** controlled change approved by the user for the delegated BA
scope. This is a normative design decision, not evidence of implementation,
stakeholder acceptance, test execution, or UAT.

### Controlled requests

- **CR-IDN-001:** Preserve the last ACTIVE ADMIN while resolving five-failure
  lockout. USER/ORGANIZER lock at five consecutive failed passwords. An ADMIN
  locks automatically only when another ACTIVE ADMIN remains. The final
  ACTIVE ADMIN stays ACTIVE and receives a fixed 15-minute password-login
  throttle with HTTP 429 and `Retry-After`; repeated requests do not extend
  it, issue tokens, or revoke existing sessions solely due to attacker
  attempts. Expiry resets the failure window; successful authorized reset
  clears failures and throttle. All ADMIN-count-reducing changes share one
  PostgreSQL serialization guard. Request-source rate limiting remains, with
  residual targeted denial-of-service risk documented.
- **CR-IDN-002:** Password length is 8..128 Unicode code points without trim,
  case conversion, or normalization. Full name is trimmed first, then counted
  at 1..120 code points. The existing normalized email contract and 254
  maximum remain. Server validation is authoritative; Web/Mobile mirror exact
  password counting and reject invalid inputs before prohibited mutation.

### Baseline and projections

All 70 FR identifiers remain stable. Ten new stable AC/TC pairs were added:
AC-IDN-01-04..07 and AC-IDN-02-05..10. Final canonical baseline contains
277 AC, 18 policy decisions, 30 business rules, and 277 BA RTM rows.
BATCH-02 scope now contains 60 AC and 77 detailed QA cases; all remain
`NOT_RUN`. Canonical UTF-8 normalized SHA-256 is recorded in
`manifest.json` and `progress.json`.

Updated identity policy, rule, acceptance, transition, error, dictionary,
FSD, UAT, RTM, manifest, technical design, ADR, test plans, traceability,
automation backlog, and implementation sequence projections. WP-08A remains
in BATCH-02; WP-08B and the history portion of AC-PAY-09-01 depend on
BATCH-05 durable sources.

No application source, migration, application test, runtime configuration,
or dependency was changed. BA structural/integrity validation was run;
application tests were not run. JSON Schema validation was skipped because
the `jsonschema` package is unavailable.

### CR-SCOPE-001 — Web-first release scope

Effective 10/12/2026 for BATCH-02 and subsequent batches, the implementation
and acceptance release scope is Web-first. This change makes React Web,
Identity, Ticketing, PostgreSQL/Flyway, REST APIs, Docker reuse and Web/system
testing IN_SCOPE. Native Android/iOS, Expo implementation and Mobile acceptance
are DEFERRED. The original canonical BA v2.1.1 requirement IDs and their
acceptance scenarios remain unchanged. Android/iOS device availability is not
a blocker for the Web-first release. No canonical requirements file or
`requirements_sha256` value is changed by this scope-only CR.

## BA v2.2.0 — 18/12/2026
- CR-BA-001: thêm 7 FR từ tính năng đã xây, 3 business rule, UC-13, 3 màn hình, 3 UAT.
- CR-BA-002: tách 24 AC gộp (thêm 33 AC con); viết lại BRD, use case, stakeholder; thêm sổ trạng thái triển khai.
- Ghi nhận CR-SCOPE-002 ở trạng thái đề xuất.
- Tổng: 77 FR, 333 AC, 33 business rule, 13 use case, 27 màn hình, 30 UAT.
