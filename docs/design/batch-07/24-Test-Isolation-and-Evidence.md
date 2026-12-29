# 24 — Test isolation and evidence (BATCH-07)

## Isolation of automated tests
- Backend integration tests run only under `-Pintegration-tests` with Testcontainers PostgreSQL 16; Kafka is inert (`localhost:1`); `TestInfrastructureIsolationGuard` refuses Development ports. They never touched the Development database.
- Frontend Playwright route-mock specs use mocked APIs. Only `tests/batch07-scanner.live.spec.mjs` (config `playwright.batch07.config.mjs`, `RUN_LIVE_TESTS=1`) talks to the live local runtime, and it creates only `LIVE-B07-*` fixtures.

## Final backend regression (`./mvnw.cmd -B -ntp verify -Pintegration-tests`)
| Run | Result |
|---|---|
| 1 | Stopped at surefire: `EventAuthorityRoutesTest` (new records route missing in `CurrentAuthorityFilter`). Fixed. ITs did not run. |
| 2 | 358 unit OK; 476 IT, **1 failure**: `CanonicalEventApiIT.TC_EVT_06_S1` (BATCH-05 code, not modified by BATCH-07) returned 400 instead of 200 on the second request variant. Log kept at `output/b07-full-regression-run2-1fail.txt` (local, not committed). |
| focused | `CanonicalEventApiIT` 84/84 + `Batch07HttpIT` 8/8 passed. |
| 3 | `BUILD SUCCESS`: 358 unit + 477 IT (before the Technical Lead closure tests). |
| 4 (final) | After the closure tests (`Batch07ClosureConcurrencyIT` 11, `Batch07HttpIT` 9, `CanonicalEventApiIT` 85, …): `BUILD SUCCESS`, EXIT=0: 358 unit + **490 IT = 848**, 0 failures, 0 errors, 0 skipped; `src` tree fingerprint `c29082601bfe9094`. Per-class list: `docs/qa/batch-07/evidence/full-regression-class-results.txt`. |

The run-2 failure is explained and reproduced deterministically (test fixture used `OffsetDateTime.toString()`, which drops `:00` seconds; ~1 run in 60): see `26-Closure-Technical-Lead-Review.md` §CLOSURE-07 and `evidence/flaky-TC_EVT_06_S1-reproduction.txt`. Production code was not changed.

## Frontend (final)
`npm run lint` clean; `npm run test:unit` 39/39; `npm run build` OK (re-run on the final tree). Playwright earlier on the same sources: screen13 20/20, permissions 12/12, screen17 12/12, regression config 147 passed / 1 skipped; live Batch07 spec 3/3 re-run on the final build. `npm ci` **was run** in the closure (see `evidence/npm-ci-result.txt`).

## Live runtime on the final build
Ticketing service restarted (pid started by me, previous pid stopped). Virtual Scanner Lab 19/19 (`evidence/scanner-lab-report.json`); Dataset v6.0 `validate` 12/12; live Playwright 3/3.

## Database fingerprints (read-only)
- Before final regression: `evidence/before-full-regression.txt`; after: `evidence/after-full-regression.txt`; baseline subset check `evidence/after-subset-check.txt` — **identical** to the pre-BATCH-07 subset (checkin rows md5 `bd495bb1…`, devices `55dca308…`, tickets `8bc8c175…`).
- `payments_md5` `491d4621…` and `voided_md5` `0704c953…` unchanged; payments 330, reservations 462, voided_tickets 350 (326 anomalous + 24 legitimate), financial_cases 10 unchanged.
- Protected VNPay payment `d6344a95…` / reservation `5b57661f…`: PENDING, VNPAY_SANDBOX, 12,000,000, refund NONE, reconciliation SCHEDULED, ticket RESERVED — unchanged.
- Counts moved only through the Lab/live/Dataset/closure-purchase runs (additive; final fingerprint `evidence/after-closure-fingerprint.txt`): events 80→150, ticket_types 220→342, tickets 801→1380, reservations 462→483, payments 330→351 (+21 real FREE/MOCK orders of `LIVE-B07-BUY-*`), devices 5→200, records 10→543; voided_tickets 350 and financial_cases 10 unchanged; baseline subset md5s identical. Attribution by fixture: `evidence/fixture-provenance.txt`.
- Disclosure: one diagnostic event named `dbg` (+1 ticket, guest `dbg-x@example.test`) was created by my own debug script in the Development DB; it explains the +1 event/ticket outside the labelled fixtures. Not deleted (no cleanup of data).

## Runtime configuration after the work
MOCK checkout on; `FORCE_OUTCOME=false`; verified-email on; VNPay initiation/recovery/refund off; nothing listening on 5174 (LAN dev server stopped); no tunnel.

## Secret audit (TC-CHK-B07-S16)
- `output/local-runtime/ticketing.log`: 0 JWT-shaped strings, 0 private-key/PGPASSWORD/`qrPayload` values, 0 device-key patterns.
- 171 changed/untracked files (excluding `docs/design/web-redesign`, `docs/design/batch-08`, `output/`): 0 occurrences of the `.env` DB password, private-key blocks, JWTs, or the <giá trị mặc định mẫu trong .env.example> default.
- **Incident:** when the dataset seeder's `psql` call failed once, Node printed the `docker` command line including the DB password into my tool output. Verified without printing it: the value equals the effective local `TICKETING_DB_PASSWORD` and the published default in `.env.example`; Postgres is bound to 127.0.0.1 only. Owner rotation recommended (procedure in `26-Closure-Technical-Lead-Review.md` §CLOSURE-11). The seeder now passes the password via environment only and redacts errors.
- LAN TLS material is in `%USERPROFILE%\.gate-keep-dev-tls` (outside the repo); delete it after the demo.

## Not done / not claimed
No physical-phone verification; (history page, scan-vs-transfer/void and both-order revoke/cancel races are now covered — see 26-Closure).
