# Hardware Acceptance Plan — QR check-in on physical phones

Status vocabulary: `NOT_EXECUTED` (no run), `BLOCKED_HARDWARE` (needs a device/tool not available), `PASS`, `FAIL`, `PASS_WITH_LIMITATION`. **No desktop/emulated result may replace a phone result.** Today every row is `NOT_EXECUTED` (no phone supplied; `adb` not installed).

Platform order, environments and support-claim rules: `platform-test-matrix.md` (iPhone Safari → Safari Home Screen → Chrome iOS → desktop; Android = `DEFERRED_HARDWARE`). Short step lists: `docs/design/mobile-verification/07-iphone-quick-steps-vi.md`, `08-android-quick-steps-vi.md`. First run `/mv-probe/` on every device and attach its JSON (no secrets).

Prerequisites (see `docs/design/mobile-verification/05-mobile-setup-guide-vi.md`): gateway up, CA trusted (padlock, no warning), demo device keys per phone, tickets for one event with ≥20 valid QR + 1 revoked/voided + 1 foreign-signature QR (print or show on a second screen). Evidence per test: device model, OS, browser+version, photo/screenshot with **no QR payload and no key visible**, time. Pre-flight on every phone (MV-00): open `/checkin`, run `isSecureContext` check via the page's camera button being enabled (the page disables it when insecure) and confirm Service Worker via browser site settings / remote inspect where available.

Owner abbreviations: D1/D2 = two phones; "Prov" = provisional admission (offline), "Auth" = authoritative (server) admission.

| ID | Group | Steps (Owner) | Expected | Refs | Status |
|---|---|---|---|---|---|
| MV-00 | Pre-flight | Open URL; padlock; connect device key | Session loads, no cert warning, no request to `localhost` | G-01/02 | NOT_EXECUTED |
| MV-01 | Camera permission & lens | Deny → UI shows denied message, manual/upload still works; allow; revoke mid-scan; try front camera via picker; rear is default | Messages per `CameraScanner.jsx`; rear default; no crash | A7-0090 | NOT_EXECUTED |
| MV-02 | QR validity | Scan valid, malformed, wrong-signature, other-event QR | Valid → ACCEPTED; others rejected with reason; nothing admitted | B07 AC | NOT_EXECUTED |
| MV-03 | Online check-in | Scan 3 valid tickets online | Auth ACCEPTED; history shows records | B07 | NOT_EXECUTED |
| MV-04 | Duplicate | Rescan same ticket on D1, then on D2 | `DUPLICATE` outcome, not a second admission | B07 C01 | NOT_EXECUTED |
| MV-05 | Offline prepare | Online: prepare bundle/lease; verify offline-ready indicator | Bundle + authority stored; trust fingerprint shown | B08 | NOT_EXECUTED |
| MV-06 | Connectivity loss | Disable Wi-Fi **and** mobile data (airplane mode with Wi-Fi off) | UI shows offline; camera still works | B08 | NOT_EXECUTED |
| MV-07 | Provisional admission | Offline scan valid tickets | Marked **provisional**, never shown as authoritative | B08 boundary | NOT_EXECUTED |
| MV-08 | Persistent queue | Offline scan 5; check pending count | Count = 5, survives next steps | B08 | NOT_EXECUTED |
| MV-09 | Close/reopen/reload | Close browser (swipe away), reopen, reload; also repeat as Home-Screen PWA | Queue + authority intact; no data loss; (note if eviction) | G-05 | NOT_EXECUTED |
| MV-10 | Background/lock | Background 1 min, lock screen 1 min, return | Scanner usable or clearly prompts restart camera; queue intact | G-04 | NOT_EXECUTED |
| MV-11 | Drop during sync | Restore network, start sync, cut network mid-way | No loss, no duplicate rows, retry later | B08 sync | NOT_EXECUTED |
| MV-12 | Recovery & retry | Restore network | Queue drains; statuses reconciled | B08 | NOT_EXECUTED |
| MV-13 | Lost response / idempotency | Weak signal/throttle so response is lost, retry | Same idempotency key → one record | B07 C01 | NOT_EXECUTED |
| MV-14 | Two phones, one ticket | D1 and D2 both offline scan same ticket, then sync | Both Prov; reconciliation flags the second as conflict/duplicate; **no claim of global prevention while offline** | B08 conflict | NOT_EXECUTED |
| MV-15 | Authority expired / revoked | Let lease expire (or admin revoke device) then scan | Offline admission refused / device locked out with message | B08 | NOT_EXECUTED |
| MV-16 | Clock skew | Set phone clock ±10 min (manual time) | Clock policy flags/blocks per policy | B08 clockPolicy | NOT_EXECUTED |
| MV-17 | Audit & reconciliation | After sync, Admin → audit view / records for the event | Events for admissions, duplicates, conflicts; counts match phones' lists | AE audit | NOT_EXECUTED |
| MV-18 | Soak | Scan 50 tickets continuously (mixed online/offline) | No freeze, memory/heat acceptable, camera still releases on stop | — | NOT_EXECUTED |
| MV-19 | A7-0094 | D2 (second physical device) tries `/api/user`, `/api/events`, `:8091` | Only check-in routes respond; others 404/unreachable | A7-0094 | NOT_EXECUTED |
| MV-20 | Install/uninstall CA | Install, verify, remove CA at the end | Clean removal, site warns again | S-01 | NOT_EXECUTED |

Result recording: copy this table into `docs/qa/mobile-verification/evidence/results-<date>.md`; never edit the table above retroactively. Exit gate for `MOBILE_HARDWARE_VERIFIED_PENDING_ACCEPTANCE`: MV-00…MV-20 each PASS or PASS_WITH_LIMITATION with evidence, on ≥1 Android and ≥1 iOS device (or an explicit Owner waiver recorded for the missing platform). Acceptance of BATCH-07/08/15 remains with the Technical Lead/Owner.
