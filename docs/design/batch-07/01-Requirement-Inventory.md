# 01 - Requirement Inventory (canonical BA v2.1.1, `docs/ba/requirements.json`, 70 FR / 277 AC in total)

The check-in group is **FR-CHK-01..09: 9 FRs, 38 ACs** (read from the file, not assumed). Ranges: AC-CHK-01 (7), 02 (4), 03 (3), 04 (3), 05 (3), 06 (7), 07 (5), 08 (3), 09 (3).

| Group | FRs | ACs |
|---|---|---|
| **Primary BATCH-07** | FR-CHK-01 (AC-01..05), 02, 03, 04, 05, 08, 09 | **24 ACs** (5+4+3+3+3+3+3) |
| BATCH-08 | FR-CHK-06 (7), FR-CHK-07 (5), AC-CHK-01-06/07 (designation); offline-sync half of AC-CHK-03-03 stays counted under primary | 14 |
| Shared (reference) | FR-TKT-05/06, FR-EVT-03/10, FR-PAY-07 | - |
| BATCH-11 | FR-RPT-03 | 3 |

Check: 24 primary + 14 BATCH-08 = 38. Readers' note: the BA FR-CHK-04 table says Staff; in this system "Staff" is a *device*, there is no STAFF role (USER/ORGANIZER/ADMIN preserved).

Per-AC detail (canonical wording is in `docs/ba/machine-readable-ac.json`; the CSV carries paraphrases and owners): `docs/qa/batch-07/requirements-inventory.csv`, `acceptance-criteria-matrix.csv`.

## Normative text that drives the design (quoted from requirements.json / 20-Policy-Decisions)
- FR-CHK-04: *"Check device trước replay; xác minh QR signature/kid, event scope, event state (PUBLISHED only; canceled/closed reject), server time window, void/refund unresolved; ... target outcomes EVENT_CANCELLED and EVENT_NOT_ACTIVE (delta)."*
- FR-CHK-09 / PD-13: active device checked before replay; same device + same canonical payload -> prior record; other device/payload -> 409 without leaking the record; invalid/revoked get structured 200 outcome and never read replays.
- FR-CHK-08: append-only audit; invalid/revoked audit must not occupy the valid key; no raw QR/key.
- PD-05: window `[validFrom, validUntil)` UTC; server time decides; client time only for timeline.
- PD-03: online gate refuses CANCELLED events. PD-06: concurrent scan/transfer/void must be consistent.
- PD-15: no raw device key or full QR in logs/exports; audit retention 365 days after event end.
- NFR-04 (10 devices, N=2: exactly 2 accepted, 0 after revoke/transfer/cancel), NFR-10 (audit), NFR-11 (p95<=2s, 5xx<=1%).

## Ambiguities needing Technical Lead decisions
1. D-B07-05: commit-order semantics for scan vs event cancellation under READ COMMITTED.
2. FR-CHK-01 says ADMIN may create global devices; whether a global device may scan every event (current behaviour) is assumed; D-B07-11.
3. "Event state PUBLISHED only" vs ticket-type window: which wins when the event is PUBLISHED but the ticket type window has closed (current: ticket window -> EXPIRED_WINDOW). Proposal: check event state first, then window (ordering table in 09).
4. COMPLETED: BA names it; confirm the event-status enum actually contains COMPLETED (not verified; OI to confirm in WP07-13).
