# MV results — E1 iPhone Safari 26.6.1 (tab) — 2026-12-18   (final log of SESSION-MOBILE; every row is filled only from a recorded observation)

Device: iPhone, iOS/Safari 26.6.1 · Wi-Fi TP-Link_DF18 · test event `MV-2026-12-18c Mobile check-in` (separate labelled event on Dev; real events were not used for scanning) · device `iphone-safari` (the only device with offline authority).
Address during the runs: `https://192.168.0.105:8443` (separate gateway container). Afterwards the topology changed to `https://192.168.0.105` (443, listener inside the `frontend` container, 26/26 gateway checks again); **the scans below were NOT repeated on the new address** (see "Not covered").

| ID | Status | Observed | Evidence | Defect |
|---|---|---|---|---|
| MV-00 | PASS | padlock, no warning, secure context, CA trusted; key accepted; event name shown | probe JSON, screenshots | — |
| MV-01 | PARTIAL | permission granted; rear camera opened and decoded a QR. Deny / revoke-mid-scan / front-camera cases not run | screenshot 16:45 | — |
| MV-02 | PARTIAL | valid ticket accepted. Malformed / wrong-signature / voided / other-event QR **not run** | server record | — |
| MV-03 | PARTIAL | 1 of 3 online scans recorded: `ACCEPTED`, entry 1, ticket `2e1734ac…` | screenshot; server `checkin_records` id 591 | — |
| MV-04 | NOT_EXECUTED | duplicate rescan not run | | |
| MV-05 | **PASS** | offline prepare succeeded: `authority`, `lease`, `bundle` all HTTP 200 at 09:52:25–26 UTC; UI "Ngoại tuyến: sẵn sàng", lease expiry shown. First attempt hung in "Đang chuẩn bị… UNCALIBRATED" because the phone had left Wi-Fi (5G) — see F-04 | gateway access log; screenshots 16:51, 16:53 | — |
| MV-06 | PARTIAL | UI showed "Mất mạng" and the offline banner; **no request reached the server between 09:53:53 and 09:56:15 UTC**. Status bar at 16:56 showed cellular bars with no Wi-Fi icon, so "Wi-Fi **and** mobile data off" is **not independently proven** | screenshot 16:56; gateway log | — |
| MV-07 | PARTIAL | banner "Kết quả quét là TẠM THỜI, 5 lượt chờ đồng bộ"; server later stored `local_decision` = `PROVISIONAL_ADMIT` ×4 and `PROVISIONAL_DENY` ×1 (none authoritative before sync). Per-scan result screens were not captured | screenshot 16:56; `offline_observations` | — |
| MV-08 | PASS | pending count 5 ("Hàng đợi: 5"); all 5 reached the server in one batch (`item_count` 5) — nothing lost | screenshot 16:56; `offline_sync_batches` | — |
| MV-09 | NOT_EXECUTED | close/reopen/reload with a non-empty queue not run (the earlier IndexedDB marker survived close/reopen 188 s — probe level only) | probe | — |
| MV-10 | NOT_EXECUTED | background/lock with the real scanner not run (probe: camera track muted on lock and recovered by itself) | probe | — |
| MV-11 | NOT_EXECUTED | cutting the network **mid-sync** not run; the sync was one clean batch | | |
| MV-12 | PARTIAL | server side reconciled: one `POST /offline/sync` 200 at 09:56:15 UTC, batch of 5 → 4 `ACCEPTED` (records 592–595, `reconciliation_status` NONE), 1 `RECORDED` deny; `checkin_records` ACCEPTED = 5 (4 + the earlier online scan); duplicateCount 0. Phone-side counters after the sync were **not captured** | gateway log; DB read-only queries; `/stats` | — |
| MV-13…MV-19 | NOT_EXECUTED | | | |
| MV-20 | PARTIAL | CA install + full trust verified; removal at the end not done | | — |

Owner statement (2026-12-18, after group 2): "tôi đã test ok rồi". Recorded as the Owner's report; no per-case evidence was captured for it, so it **does not turn any row to PASS**.

Cross-checks that agree: scan screen = server record (outcome, entry no, ticket prefix, device); the 5-item offline queue = the 5 observations server-side.
**Not covered:** everything marked NOT_EXECUTED/PARTIAL above; the scans on the final topology (`https://192.168.0.105`, 443); Safari Home Screen app (E2); app-level scans on Chrome iOS (E3); real desktop browsers (E6/E7); Android (E4/E5, `DEFERRED_HARDWARE`).
