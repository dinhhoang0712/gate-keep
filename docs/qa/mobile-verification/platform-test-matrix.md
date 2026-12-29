# Platform test matrix — OS × browser × mode

Vocabulary: `NOT_EXECUTED`, `DEFERRED_HARDWARE` (no physical device available — never PASS), `PASS`, `FAIL`, `PASS_WITH_LIMITATION`, `PARTIAL_AUTOMATED` (desktop automation only, probe-level). Test ids MV-00…MV-20 are in `hardware-acceptance-plan.md`. A cell is only filled by a recorded run with evidence; **desktop automation never fills a phone row.**

| Env | Device / OS | Browser | Mode | Order | Probe `/mv-probe/` | MV-00…MV-20 | Notes |
|---|---|---|---|---|---|---|---|
| E1 | iPhone (Owner), iOS/Safari 26.6.1 | Safari | tab | **1** | **PASS** 2026-12-18 (`evidence/probe-iphone-safari-tab-2026-12-18.md`) | **PARTIAL** — PASS: MV-00, MV-05, MV-08; PARTIAL: MV-01/02/03/06/07/12/20; NOT_EXECUTED: MV-04/09/10/11/13–19 (`evidence/results-iphone-safari-tab-2026-12-18.md`) | camera, torch, SW, IDB, RS256 OK; online + offline + sync verified end to end on the old address `:8443`, **not repeated on `https://<IP>` (443)**; Owner reported "test ok" without per-case evidence (not counted) |
| E2 | iPhone | Safari | Home Screen app | 2 | NOT_EXECUTED | NOT_EXECUTED | own storage ≠ tab: use device `iphone-safari-pwa`; MV-09/10 focus |
| E3 | iPhone, CriOS 159 / iOS 26.6.1 | Chrome (iOS) | tab | 3 | **PASS** 2026-12-18 after enabling camera permission (`evidence/probe-iphone-chrome-2026-12-18.md`): camera, torch, SW registered+activated, IDB persisted | NOT_EXECUTED (the device-key connect screen was reached and the device was scanned in via the PC-shown QR; no scan result was recorded) | first run `NotAllowedError` = permission; background/lock not yet tried |
| E4 | Android | Chrome | tab | — | DEFERRED_HARDWARE | DEFERRED_HARDWARE | no device yet; guide `08-android-quick-steps-vi.md` ready |
| E5 | Android | Chrome | installed PWA | — | DEFERRED_HARDWARE | DEFERRED_HARDWARE | same |
| E6 | Windows PC | Chrome / Edge | tab | 4 | PARTIAL_AUTOMATED (Chromium 153, fake camera) | NOT_EXECUTED | real webcam run is possible by the Owner on the PC |
| E7 | Windows PC | Firefox | tab | 5 | PARTIAL_AUTOMATED (Firefox 157, fake camera; `persist()` prompt noted) | NOT_EXECUTED | |
| E9 | iPhone, Zalo in-app browser (WKWebView) | — | in-app | — | probe done (`evidence/probe-iphone-zalo-inapp-2026-12-18.md`): camera OK, **no Service Worker** | NOT_EXECUTED | unsupported mode, documented only |
| E8 | (Playwright WebKit on Windows) | — | — | — | PARTIAL_AUTOMATED (no `getUserMedia` in this build) | not a Safari substitute | evidence of probe code only |

## Which MV tests apply where
All MV tests apply to E1–E5. Platform-specific emphasis:

| Concern | E1 | E2 | E3 | E4/E5 | E6/E7 |
|---|---|---|---|---|---|
| MV-01 camera permission re-prompt behaviour | ✔ | ✔ | ✔ | ✔ | ✔ |
| MV-06 true Wi-Fi + mobile-data cut | ✔ | ✔ | ✔ | ✔ | Wi-Fi/Ethernet off |
| MV-09 close/reopen/eviction (also re-check after 24 h and after 7 days of non-use for E1/E2) | ✔ | ✔ | ✔ | ✔ | ✔ |
| MV-10 background/lock camera recovery | ✔ | ✔ | ✔ | ✔ | tab switch/minimise |
| Offline shell reload (SW) | ✔ | ✔ | check, expect unknown | ✔ | ✔ |
| Install to Home Screen | n/a | ✔ | check | ✔ | optional |
| MV-17/18 audit + soak | ✔ | ✔ | ✔ | ✔ | ✔ |

## Exit criteria for a support claim
A platform may be listed "supported" only when its row has MV-00…MV-20 each `PASS`/`PASS_WITH_LIMITATION` with evidence. Otherwise it is documented as not claimed. Android stays `DEFERRED_HARDWARE` until a device is used. No browser-specific code path, relaxed CSP/TLS, disabled verification or weakened admission rule may be introduced to turn a cell green.

## Run order for the Owner (iPhone first)  — as built at session close
1. PC: `scripts\mobile\mobile-up.ps1 -Lan` (recreates the Dev `frontend` container with the optional HTTPS listener; needs `VITE_*_SERVICE_URL=/` in `.env`) → 26 automatic checks → `mobile-prepare.ps1 apply --owner-authorized` for data/devices.
2. E1: CA (Safari only) → `https://<IP>/mv-probe/` → MV-00…MV-20.
3. E2 then E3 with the same procedure (their own device keys).
4. E6/E7 on the PC. Android when a device exists (`DEFERRED_HARDWARE`).
5. End: `mobile-prepare.ps1 cleanup --owner-authorized` (revoke, no delete) → `mobile-down.ps1`.

**Support claim at session close:** none. No platform has MV-00…MV-20 all `PASS`/`PASS_WITH_LIMITATION`, so no OS × browser is declared "supported" (see exit criteria above).
