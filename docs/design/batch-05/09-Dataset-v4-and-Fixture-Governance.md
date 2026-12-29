# BATCH-05 — Standard Dataset v4.0 proposal and fixture governance (planning only; nothing seeded)

## 1. Principles
- v4.0 is **additive** over v3.0 (BATCH-04); v3.0 rows and roster accounts are never mutated or deleted.
- Financial history is created **only through public APIs** (MOCK flow) or by a **real Sandbox transaction** operated by a human; **no SQL-fabricated payments, no invented provider transaction numbers, no copied provider payloads**.
- Every payment row carries its provider environment (`MOCK`, `SANDBOX`); legacy rows are `UNKNOWN_LEGACY`.
- The main DB never keeps an unresolved financial fixture (no stuck PENDING, no open case, no REFUND_REQUIRED left by a test). Fault, crash and race scenarios run **only on an isolated database or Testcontainers**.
- Targets are planning aims, not forced: ~400–450 reservations, ~650–850 tickets, ~350–400 payments, ~6–8 real Sandbox successes.

## 2. Proposed additions over v3.0 (approximate; the final count is whatever the seeder actually creates)
| Class | Approx. additions | Source |
|---|---|---|
| MOCK COMPLETED (paid tickets, several events, mixed quantities and coupons) | ~150 | public API through the MOCK provider |
| FREE reservations (no payment obligation) | ~20 | public API |
| MOCK FAILED / cancelled payments | ~15 | public API |
| Real Sandbox success (`SANDBOX`) | ~6–8 | operator-driven Level 3 |
| Sandbox user-cancelled / expired | 1–2 each | operator-driven Level 3 |
| Sandbox refund resolved (after approval) | 1 | operator-driven Level 3 |
| Totals vs v3.0 | ≈ +200 reservations, ≈ +370 tickets, ≈ +193 payments | — |

Dataset actual counts are recorded after generation, never estimated in evidence.

## 3. Roster safety
Existing roster accounts, events and reservations keep their identity and state. New fixtures use dedicated buyer accounts created for v4.0 and listed in the manifest. No deletion or update by name or e-mail pattern.

## 4. Fixture manifest (per execution)
Fields: manifest id, test case ids, creating run id, timestamp, environment (L1/L2/L3/isolated), for each created object `{type, id, owner, status_at_creation}`, cleanup policy, cleanup outcome. Stored under `docs/qa/batch-05/evidence/` with no secrets or raw provider payloads.

## 5. Cleanup plan
1. Dry run: list the exact IDs from the manifest and their current state; abort if any ID is not in the manifest or not in a cleanable state.
2. Cleanup by **exact IDs only**, in dependency order, inside a transaction on the isolated DB; on the main DB only through approved public flows (cancel, expire) — never SQL deletes of financial rows.
3. Post-cleanup integrity checks: counts equal baseline ± documented additions, no PENDING/REFUND_REQUIRED/open case introduced, ticket/inventory counters consistent, roster untouched.
4. Anything that cannot be cleaned is reported as an open obligation, not hidden.

## 6. Seeding and gates
The seeder/utility is a WP05-09 deliverable; real-Sandbox rows are produced only after gate G6 with Owner approval. Level 1/2 scenarios may run earlier on isolated storage.
