# 22 - Virtual Scanner Lab (Dev/QA tool)

`scripts/scanner-lab/scanner-lab.mjs` (Node >= 20, no dependency). It sends real authenticated HTTP requests - ORGANIZER/ADMIN/holder logins against Identity, device registration and `POST /api/checkin` with **separately registered devices**. There is **no simulation endpoint** in the product and none was added.

```
node scripts/scanner-lab/scanner-lab.mjs                 # dry run: prints the bounded plan, sends nothing
node scripts/scanner-lab/scanner-lab.mjs --apply [--devices 10] [--tickets 40] [--concurrency 20] [--scenarios all|single,replay,...] [--out file]
```
Bounds: devices 2..50, tickets 4..200, concurrency 1..50. Fixtures are dedicated events named `LAB-B07-<timestamp> main|other|cancelled` (guest tickets held by seeded verified USER accounts; a QR is only ever shown to its holder, so the lab fetches each QR as that holder). Passwords come from the ignored `.env`; keys/tokens/QR payloads are never printed or written.

| Scenario | Assertion |
|---|---|
| single | 1 device, 1 ticket -> ACCEPTED entry 1 |
| multi-device | 10 devices x 1 ticket (N=1) -> exactly 1 ACCEPTED, rest DUPLICATE |
| multi-entry | 10 devices x 1 ticket (N=2) -> exactly 2 ACCEPTED (entries 1,2) |
| replay | same device/key/payload -> same result; 12 parallel retries -> no 5xx, identical |
| conflict | same identifier from another device, or with changed payload -> 409 |
| different | 40 tickets x 10 devices in parallel -> all ACCEPTED |
| revoked | revoked device -> DEVICE_REVOKED x5; the ticket stays admissible elsewhere |
| invalid | blank -> 400, oversized -> 400, tampered/garbage -> INVALID_SIGNATURE |
| wrong-event | other event's ticket on an event-scoped device -> WRONG_EVENT; accepted at its own gate |
| cancelled | admit, cancel event, re-scan and fresh ticket -> EVENT_CANCELLED; accepted history kept (verified through the history API) |

Report (`docs/qa/batch-07/evidence/scanner-lab-report.json`): outcome mix, HTTP status mix, 5xx count, requests, seconds, throughput, p50/p95/p99/max, per-check PASS/FAIL, accepted count read back through the history API.

First live run that found a real defect: with the pre-fix build 10 concurrent scans hung for 30 s (Hikari pool starvation caused by non-transactional JDBC under open-in-view). After the fix, final re-run on the final build (2026-12-13): 19/19 checks (includes the oversized-payload check), 94 requests in 1.17 s (80.1 req/s), p50 60.1 ms, p95 186.0 ms, p99 238.2 ms (latest run, closure; the previous run on the same build gave p95 136.2 ms — figures vary with machine load), 0 x 5xx, HTTP 200 x90 / 400 x2 / 409 x2, outcome mix ACCEPTED 62 / DUPLICATE 17 / DEVICE_REVOKED 5 / INVALID_SIGNATURE 3 / EVENT_CANCELLED 2 / HTTP 409 2 / HTTP 400 2 / WRONG_EVENT 1 (NFR-11: p95 <= 2 s, 5xx <= 1 % met on this workstation; not a capacity benchmark).

Side effects on the Development DB are exactly the fixtures above (see `24-Test-Isolation-and-Evidence.md` for the attribution); nothing is deleted.
