# BATCH-05 — Work packages, dependency graph and gates

Generated from `docs/qa/batch-05/implementation-tasks.json`. No implementation stage may start before gate G0.

## Gates

| Gate | Name | Criteria |
|---|---|---|
| G0 | Design freeze | Technical Lead approves this Detailed Design and decision register; no production code before G0 |
| G1 | QA baseline frozen | validate_batch05_artifacts.py passes; every AC traced; all TC NOT_RUN |
| G2 | Backend and migration verified in isolation | Testcontainers only: MigrationV17GuardIT, Level 1 and Level 2 suites, BATCH-02/03/04 regression green; main database untouched |
| G3 | Main database migration | Separate approval: read-only preflight, verified backup, identified application process, then Flyway V17; not part of G2 |
| G4 | Web complete | Lint, unit, build, mocked and live isolated Web suites green against hardened backend |
| G5 | Sandbox activation | All hardening gates (G2, G3, G4) passed; Project Owner actions done; TL approves enabling vnpay and the restricted callback exposure |
| G6 | Dataset extension | Sandbox evidence exists; dataset manifest and dry-run approved; additive apply and validate |
| G7 | Final acceptance | All mandatory TC executed with evidence; findings dispositioned; acceptance record |

## Work packages

| WP | Title | Role | Depends on | Gate |
|---|---|---|---|---|
| WP05-00 | Design freeze and decision register approval | TL | - | G0 |
| WP05-QA0 | QA baseline freeze and artifact validator | QA | WP05-00 | G1 |
| WP05-01 | V17 migration (guard-and-fail) and isolated migration verification | BE/DB | WP05-00, WP05-QA0 | G2 |
| WP05-02 | Durable reconciliation engine, claims, schedule, alert creation (D-01, D-07) | BE | WP05-01 | G2 |
| WP05-03 | Provider registry/capabilities, IPN/query hardening, provider events, environment, amount limits (D-04, D-08, D-11, D-14) | BE | WP05-01 | G2 |
| WP05-04 | Refund eligibility, durable claim, safe execution, transfer/check-in boundaries (D-05, D-06, D-10) | BE | WP05-01, WP05-03 | G2 |
| WP05-05 | Buyer lookup fix, Admin financial APIs, cases and dispositions (D-03, D-12, D-13) | BE/API | WP05-02, WP05-04 | G2 |
| WP05-06 | Web: payment methods, states, reconciliation/refund messaging, Admin screens | FE | WP05-05 | G4 |
| WP05-07 | VNPay simulator and deterministic Level 1/2 integration suites | QA/BE | WP05-02, WP05-03, WP05-04, WP05-05 | G2 |
| WP05-08 | Restricted IPN connectivity, Sandbox activation, Level 3 and live Web (replaces WEB04-19) | QA/OPS | WP05-06, WP05-07 | G5 |
| WP05-09 | Standard Dataset v4.0 extension | DATA | WP05-08 | G6 |
| WP05-10 | Final QA, regression, acceptance record | QA/TL | WP05-09 | G7 |

## Dependency graph

```
WP05-00 -> WP05-QA0 -> WP05-01 -+-> WP05-02 -----------+
                               +-> WP05-03 -+-> WP05-04 -+-> WP05-05 -> WP05-06 --+
                                            |            |                        |
                                            +------------+-> WP05-07 -------------+-> WP05-08 -> WP05-09 -> WP05-10
```

Edges (authoritative): WP05-QA0 <- WP05-00; WP05-01 <- WP05-00+WP05-QA0; WP05-02 <- WP05-01; WP05-03 <- WP05-01; WP05-04 <- WP05-01+WP05-03; WP05-05 <- WP05-02+WP05-04; WP05-06 <- WP05-05; WP05-07 <- WP05-02+WP05-03+WP05-04+WP05-05; WP05-08 <- WP05-06+WP05-07; WP05-09 <- WP05-08; WP05-10 <- WP05-09

## Separation required by the Technical Lead

1. Design freeze: WP05-00, WP05-QA0 (G0, G1).
2. Backend and migration verification in isolation: WP05-01..05, 07 on Testcontainers only (G2).
3. Main-database migration: a separate approval (G3) after read-only preflight and verified backup; never part of G2.
4. Web completion: WP05-06 (G4).
5. Sandbox activation: WP05-08 only after G2, G3, G4 and Project Owner actions (G5).
6. Dataset extension: WP05-09 (G6) after Sandbox evidence exists.
7. Final acceptance: WP05-10 (G7).

Quality gates per package are the `test_cases` lists in `implementation-tasks.json`; a package is complete only when its mandatory cases are executed with the evidence listed in `test-cases.json`.
