# 04 - Frontend System Audit (SOURCE; no browser run)

Existing: `/checkin` (`frontend/src/pages/CheckinPage/Checkin.jsx`, `CameraScanner.jsx` with `jsqr` already a dependency - no new package needed), `checkinService.js` (IndexedDB queue, Web Locks, batch sync), `checkinCrypto.js` (local RS256 verify with cached JWKS), `/admin/devices` (ADMIN only; list/create/revoke), PWA manifest.

| ID | Observation | Location |
|---|---|---|
| F7-07 | Automatic offline admission: local outcome ACCEPTED displayed with the success banner when network fails/offline; any browser with a key can do it | checkinService.js:41-70, Checkin.jsx:11 |
| F7-08 | Device key in `localStorage` | Checkin.jsx:21,73 |
| F7-09 | Device UI ADMIN-only, no per-event list, cancelled events selectable | AppRoutes.jsx:43, AdminDevices.jsx |
| - | Unknown outcomes render as generic 'TỪ CHỐI'; EVENT_* outcomes absent from `outcomes` map | checkinCrypto.js |
| - | Local window check uses `floor(now)>vu` (inclusive end) | checkinCrypto.js:30 |
| + | Already good: busy lock + 3 s same-payload debounce, persistence before network, UUID per scan kept for retry, `qrPayload` cleared after ACK, response validated against request key | checkinService.js |
| - | Camera permission, unsupported-browser messaging, responsive layout not evidenced (needs Playwright) | CameraScanner.jsx |

Playwright specs for scanner/device screens: none found (`frontend/tests` has batch02+ specs only). No Mobile/Expo change is proposed.
