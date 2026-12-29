# Handoff — backend ports bound to 0.0.0.0 (for CLAUDE MASTER and SESSION-B15)

Observed 2026-12-18 on the running Development containers (`docker inspect`): `identity-service` 8087 and `ticketing-platform` 8091 are published on `0.0.0.0` and `::`. `docker-compose.yml` defaults both to `127.0.0.1` (`API_BIND_ADDRESS`), so the containers are older than the current compose or were started with an override. Any device on the same Wi-Fi can reach those APIs directly, bypassing the frontend proxy limits and the phone HTTPS listener's allow-list.

Mobile session impact: `scripts/mobile/mobile-up.ps1 -Lan` now **refuses** to open the phone HTTPS port while such bindings exist (override only with `-AcknowledgeExposedBackend`, for a trusted private network).

Requested action (not performed by SESSION-MOBILE — rule: no restart/recreate of Development): recreate `identity-service` and `ticketing-platform` from the current compose with `API_BIND_ADDRESS` unset/`127.0.0.1`, then confirm with:
`docker inspect -f "{{json .NetworkSettings.Ports}}" identity-service ticketing-platform` → HostIp `127.0.0.1` only.
Also: `frontend` publishes `0.0.0.0:5173` (by design, the entry point); the phone HTTPS listener now lives inside that same container (`443`→`8443`, only while `mobile-up.ps1` has been run).
Decision needed from CLAUDE MASTER/B15 by the iPhone session; no direct channel from this session, so the Owner is asked to relay.

**Status at session close (2026-12-18): still open.** The Owner accepted the exposure for the demo on a Private Wi-Fi (`-AcknowledgeExposedBackend` was used). Obligation moved to BATCH-15 — see `handoff-session-mobile.md`.
