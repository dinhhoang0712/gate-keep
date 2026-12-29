# 02 — Technology Decision Matrix

Sources (official, read 2026-12-18): [Tailscale Serve](https://tailscale.com/kb/1312/serve) / [Enabling HTTPS](https://tailscale.com/kb/1153); [Cloudflare Quick Tunnels](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/); [Chrome port forwarding](https://developer.chrome.com/docs/devtools/remote-debugging/local-server) and [Android: access local server](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server); [Apple: trust installed certificate profiles](https://support.apple.com/102390); [mkcert README](https://github.com/FiloSottile/mkcert). Browser behaviour not stated by these pages is marked *H* (hypothesis, to verify on the phone).

## Option facts that drive the decision

| Option | Key facts |
|---|---|
| A. Local HTTPS (private CA + NGINX) | Works on LAN/hotspot **without Internet**. Each phone must install the CA; iOS additionally requires Settings → General → About → Certificate Trust Settings → full trust (Apple). mkcert adds a PC-wide trust-store install and long-lived CA key; the repo's openssl script (14-day CA, keys outside repo, no OS store change) already does the job. IP in SAN changes with DHCP (re-issue). |
| B. Tailscale Serve | Real publicly-trusted cert for `*.ts.net`, **no CA install**; reachable only inside the tailnet (not public). Needs an account, Tailscale app on every phone, Internet for control plane/cert issue; HTTPS must be enabled in the tailnet; machine names appear in the public CT log. Not usable on an isolated Wi-Fi. |
| C. Cloudflare quick tunnel / ngrok | Real cert, zero client setup, works over mobile data. Quick tunnel: no account, ≤200 in-flight requests, no uptime guarantee, testing only; URL public unless protected. Exposes Dev stack to the Internet → needs explicit Owner approval; offline demos still need the phone to *lose* connectivity afterwards. `cloudflared` is already installed; `ngrok` is not. |
| D. USB: `adb reverse` / DevTools port forwarding | Phone sees `localhost:<port>` → secure context without any certificate, no Wi-Fi, no Internet. Android + Chrome only, one cable per phone, cannot test real Wi-Fi/mobile-data loss (the cable is the network) — so offline tests must use airplane-mode + USB-only reverse, not equal to field conditions. `adb` not installed. |
| E. Public staging (cloud) | Proper domain + cert, best for lecturers anywhere. Cost, secrets, data, deployment pipeline → out of "student demo" scope and needs approval (cost/security). |

## Scores (0–5, higher is better)

| Criterion | A Local HTTPS | B Tailscale | C Tunnel | D USB | E Cloud |
|---|---|---|---|---|---|
| Android + iOS | 5 | 5 | 5 | 2 (Android only) | 5 |
| Real camera | 5 | 5 | 5 | 5 | 5 |
| Service Worker / offline PWA | 5 | 5 | 5 | 5 | 5 |
| Security (exposure) | 4 (LAN only, allow-list) | 4 | 2 | 5 | 3 |
| Cost | 5 | 4 (free tier) | 4 | 5 | 1 |
| Simplicity for presenters | 3 (CA install) | 3 | 5 | 3 | 4 |
| No Internet needed | **5** | 1 | 1 | 5 | 1 |
| Many devices at once | 5 | 4 | 4 | 1 | 5 |
| Reproducibility | 4 | 3 | 2 (random URL) | 3 | 4 |
| Fresh-Clone Docker fit | 5 (one profile) | 3 | 3 | 4 | 2 |
| Lecturer demo | 4 | 3 | 4 | 2 | 5 |
| **Total (/55)** | **50** | 40 | 40 | 40 | 40 |

(Scores are judgement; the *No Internet needed* and *Many devices* rows decide it: Gate-Keep's value proposition is operating on unreliable networks, and the Hardware Acceptance plan needs ≥2 phones plus Wi-Fi/data cut-offs.)

## Decision

* **Primary — A: local HTTPS gateway** (TLS-terminating NGINX container in front of the check-in PWA, private CA from the existing openssl script, SAN = LAN IP, allow-list of exactly the 7 check-in routes + JWKS). Proven on the PC side (see `docs/qa/mobile-verification/poc-report.md`).
* **Fallback 1 — D: `adb reverse`** for a single Android phone when no certificate can be installed or the Wi-Fi blocks client-to-client traffic (AP isolation). Documented, **not executed** (`adb` absent, no device) → BLOCKED_HARDWARE.
* **Fallback 2 — B: Tailscale Serve** when the demo must include remote participants. Needs Owner decision (account, Internet).
* **Rejected for default**: C (public exposure of a Dev stack; only with explicit Owner approval and an NGINX allow-list in front), E (cost, out of scope).

mkcert is *not* adopted: it needs a new tool and changes the PC trust store; the repo script achieves the same with no new dependency (AGENTS.md: no new dependency without approval). Hardening of that script (Name Constraints, hostname SAN) is proposed in 04.
