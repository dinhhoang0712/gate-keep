# 06 - Offline QR Verification Design (PROPOSAL; existing QR protocol unchanged)

## Local verification pipeline (order is normative)
| # | Check | Failure => local refusal reason (client-local, not an API code) |
|---|---|---|
| 1 | secure context + `crypto.subtle` available; Web Locks available | `UNSUPPORTED_BROWSER` |
| 2 | valid certificate present, signature verified against pinned JWKS key, `typ/ver/did/eid/nbf/exp` ok, snapshot hash ok | `NO_CERTIFICATE`, `CERTIFICATE_INVALID`, `CERTIFICATE_EXPIRED`, `NOT_DESIGNATED` |
| 3 | clock sanity (below) | `CLOCK_SUSPECT` |
| 4 | snapshot freshness `now - snapshot.at <= staleness limit` | `SNAPSHOT_STALE` |
| 5 | known state: `eventStatus == PUBLISHED`, `now < eventEndsAt`, device not known revoked, certificate not marked unusable | `KNOWN_EVENT_CANCELLED`, `KNOWN_EVENT_NOT_ACTIVE`, `KNOWN_DEVICE_REVOKED` |
| 6 | QR shape: length <= 4096 (existing `MAX_QR_LENGTH`), exactly three `.`-separated parts, base64url decodes, JSON parses, `tid/eid/tt` UUIDs, `vf/vu` integers, `me` absent or integer >= 1 (cap 50, BRule-011) | `MALFORMED_QR` |
| 7 | `kid` in certificate `qk` and in JWKS (unknown `kid` => refuse; **never** fall back to another key) | `UNKNOWN_KID` |
| 8 | RS256 `RSASSA-PKCS1-v1_5/SHA-256` verify over the ASCII bytes of part 2 (exactly what `TicketQrSigner`/`TicketQrVerifier` sign/verify) | `BAD_SIGNATURE` |
| 9 | `claims.eid == certificate.eid` | `WRONG_EVENT` |
| 10 | window `vf <= nowSec < vu` (**half-open**, fixes F8-07) | `OUTSIDE_WINDOW` |
| 11 | ticket id in `snapshot.denied` | `KNOWN_TICKET_NOT_ADMISSIBLE` |
| 12 | local duplicate: provisional entries already queued for `tid` >= `me` (default 1) | `LOCAL_DUPLICATE` |
| 13 | storage write of the queue record succeeds (**before** the operator sees a result) | `STORAGE_UNAVAILABLE` |
Only when 1-13 pass: local state `PROVISIONAL`.

## Design answers to the research list
| Topic | Decision |
|---|---|
| RS256 verification | WebCrypto, `extractable=false` imported public key; no JS crypto library (no new dependency) |
| Public-key distribution | JWKS over HTTPS at provisioning; the certificate's `qk` states which `kid` values the server accepts |
| Certificate trust | doc 05; JWKS fetched only over TLS; no trust-on-first-use of an http origin |
| Event / ticket identity | `eid` must equal the certificate's event; `tid` used only as an identifier, never as proof of ownership |
| Ticket validity | window + snapshot deny list; **the server re-evaluates everything** (void, hold, refund, transfer, entries, event state) |
| Offline validity window | local only: `max(cert.nbf, vf) <= now < min(cert.exp, vu, eventEndsAt)` |
| Payload version | the QR has no version claim (F8-16). Unknown extra claims are ignored, missing required claims refuse. A future v2 must use a new `kid`/prefix; out of scope |
| Malformed QR | never throws to the UI; refuse with `MALFORMED_QR`; the raw text is **not** persisted for refusals |
| Historical ticket protection | transferred/voided/refunded-before-snapshot tickets are in `denied`; later changes are caught at sync (TICKET_VOIDED) |
| Known revocation info | what the device learned at last online contact; stored with timestamp, shown in UI |
| Stale-data risk | bounded by staleness limit + `exp`; residual risk documented (doc 12): post-snapshot void/transfer before window opening |
| Clock sanity (DR-10) | store `lastServerTime` (from certificate `st` or any server `Date`/`serverReceivedAt`) and a monotonic anchor (`performance.timeOrigin + performance.now()`); refuse if `Date.now() < lastServerTime - tolerance` or if wall-clock vs monotonic drift > tolerance since the anchor. Cannot stop a determined manipulator; the server's own time decides at sync |

## Private keys
The scanner receives only public JWKS material and a signed certificate. The QR signing private key (`RsaKeyProvider`) and any certificate signing private key never leave the server. A QR proves *the server issued this ticket*, not that it is unspent; a locally verified QR is **never** an authoritative admission (DR-01).

## Corrections needed in existing client code (post-B07 delta audit decides where)
`checkinCrypto.js verifyOffline`: inclusive upper bound; returns `ACCEPTED`/`PENDING` labels; trusts any `kid` present in cached JWKS without a certificate; no `me` cap; no `typ`. All to be replaced, not patched in place, by a dedicated offline module.
