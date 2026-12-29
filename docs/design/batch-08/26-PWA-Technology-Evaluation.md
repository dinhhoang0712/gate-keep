# 26 - PWA / Browser Technology Evaluation

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: PROPOSED. **Nothing was installed.** Project versions come from `frontend/package.json`: React ^19.2.8, react-dom ^19.2.8, react-router-dom ^7.18.4, Vite ^8.3.0, jsqr ^1.4.0. No PWA library, no Dexie, no Workbox present today.

## Evidence quality (read this first)

Web research in this phase was limited: searches confirmed that `vite-plugin-pwa` 1.3.0 release notes list "Add vite 8 peer dependency support" (via release-notes aggregator and GitHub issue #923), and returned only unclear version data for Dexie (4.0.11 vs 4.2.1 seen on mirrors; **latest unconfirmed**). All other statements below (browser support, licences, maintenance) come from my prior knowledge and are labelled `UNVERIFIED-PRIOR` - they must be verified against MDN / caniuse / npm / the licence file before the TL relies on them. No candidate is "ADOPT" on web evidence alone; adoption of anything that is a dependency requires TL approval under AGENTS.md.

## Classification

| Candidate | Class | Reason (short) |
|---|---|---|
| Native Service Worker (existing `checkinPwa.js` -> `checkin-sw.js`) | **RETAIN** (extend) | Already in repo, no dependency, tiny, controlled. Must add: no skipWaiting/auto-reload with unsynced records; version handshake with queue schema |
| Workbox (precaching, routing, strategies) | **DEFER** | New dependency; value is mostly precache manifest which the in-house Vite plugin already produces; revisit if SW grows |
| Workbox `background-sync` / BackgroundSyncPlugin | **REJECT** | Would create a second queue competing with the app's own IndexedDB queue; replays outside app control break the batch/seq protocol and partial-ack handling |
| `vite-plugin-pwa` | **DEFER** (CONDITIONAL on Vite 8 verification) | Release notes show Vite 8 peer support (1.3.0); adds dependency + build-time SW generation; current custom plugin suffices. Re-evaluate only if manifest/update UX grows |
| Native IndexedDB (own thin wrapper over `indexedDB`) | **ADOPT** | Zero dependency, full control over transactions, durability and versioned upgrades; the existing `checkinStore.js` is the seed |
| Dexie.js | **CONDITIONAL** | Apache-2.0 (UNVERIFIED-PRIOR), actively maintained (UNVERIFIED), ~30 kB min/gz order-of-magnitude (UNVERIFIED). Nicer transactions and upgrade handling; but new dependency and its transaction/zone behaviour must be PoC-tested (PoC-03). Decide after PoC; native is the default |
| Web Crypto API | **ADOPT** | Built-in; RSASSA-PKCS1-v1_5 verify, ECDSA P-256 sign, SHA-256; non-extractable keys. Secure-context (HTTPS) only - LAN demo needs the existing cert scripts |
| Web Locks API | **ADOPT** with fail-closed fallback | Needed for single-writer drain and single "active scanner tab". Broadly supported in current evergreen browsers (UNVERIFIED-PRIOR). If missing: offline authority is **not** offered (fail closed) |
| BroadcastChannel | **ADOPT** (advisory only) | UI sync across tabs; **never** a correctness mechanism (messages can be lost). Correctness uses IndexedDB transactions + Web Locks |
| StorageManager (`persist()`, `estimate()`) | **ADOPT** | Request persistence at activation; show quota; if denied, show a persistent warning and cap queue size. `persist()` is a request, not a guarantee, and behaviour differs by browser (UNVERIFIED-PRIOR) |
| Background Sync API (native) | **REJECT** as a mechanism; optional opportunistic trigger | Chromium-only (UNVERIFIED-PRIOR), not on iOS Safari/Firefox; cannot be relied on. Sync is user/app-driven with retry timers while the app is open |
| Periodic Background Sync | **REJECT** | Same reasons plus permission gating |
| `navigator.onLine` | **DEFER** as signal only | Unreliable (true behind captive portals); connectivity is determined by an actual authenticated request outcome |

## Per-candidate matrix (condensed)

| Candidate | Version compat. with project | Failure behaviour | Testability | Bundle impact | Security notes |
|---|---|---|---|---|---|
| Native SW | none | stale SW on failed update; mitigated by version handshake | Playwright route/SW tests (existing infra) | 0 deps | scope `/` allowed by NGINX header; no API caching |
| Native IndexedDB | none | `QuotaExceededError`, `AbortError`, blocked upgrades; all handled as "NOT recorded" (no local success shown) | fake-indexeddb is a dependency -> use real browser (Playwright) | 0 | origin-scoped, not encrypted at rest |
| Dexie | React 19 / Vite 8 agnostic (library) | wraps same errors; upgrade-blocked events | same | adds library | same as native |
| Web Locks | n/a | unsupported => feature off | Playwright multi-page | 0 | none |
| Web Crypto | n/a | unsupported/insecure context => offline off | Node + browser | 0 | non-extractable != hardware-backed |
| Workbox | needs build integration | n/a | n/a | adds deps | supply-chain surface |

## SW and app lifecycle rules (normative)

1. The queue lives in the **page + IndexedDB**, never in the SW. The SW only serves static assets and the `/checkin` shell.
2. New SW versions install in the background but are **not activated/reloaded** while any tab has unsynced or `SENDING_UNKNOWN` items; staff see "update available - sync first". No `skipWaiting()`, no auto-reload.
3. Queue schema version is stored in IndexedDB `meta`; a page refuses to open a newer-schema DB with an older bundle and vice versa (shows "reload after sync").
4. SW never caches `/api/**`, never intercepts POSTs, never retries them (matches NGINX "no duplicate retry" requirement).
5. Cache name rotates with asset hash (existing); old caches deleted only on activate.

## Recommendation for TL

Adopt native SW (retain), native IndexedDB, Web Crypto, Web Locks (+ fail-closed), BroadcastChannel (advisory), StorageManager. Defer Workbox and vite-plugin-pwa. Reject Background Sync as a mechanism. Dexie only after PoC-03 and explicit TL approval of a new dependency (D-B08-28).
