# 07 - Device Authentication and Authorization

## Authentication (SOURCE)
Credential: opaque symmetric API key, `SecureRandom` 32 bytes, base64url (256-bit entropy); header `X-Device-Key`; stored as unsalted SHA-256 (adequate for high-entropy secrets; DB equality lookup). No expiry/rotation by design (revoke + new device). Revocation: status check on each scan (not cached server-side). Device identity is *derived from the key*, never from the request body (request DTO has no deviceId) - the client cannot spoof it. Event scope comes from the device row, not the client (WORKS). Authentication failure is a 200 structured outcome per product decision; no rate limit (F7-11).
Credential leakage review: not in list DTOs (DeviceResponse), not logged by the check-in services (they log ticket/device ids and outcomes; **raw QR is not logged**; debug log in verifier logs the exception text only); register response returns it once (by design); web client stores it in `localStorage` (F7-08); docs/screens not inspected for screenshots; no reports contain a key.

## Authorization
| Case | Current | Verdict |
|---|---|---|
| Active device, same event | admitted | OK |
| Revoked | DEVICE_REVOKED | OK unless F7-01/F7-02 race |
| Unknown / empty key | DEVICE_NOT_FOUND | OK |
| Event-scoped to other event | WRONG_EVENT | OK |
| Global device | any event | OK (D-B07-11) |
| Cancelled-event device operations | register allowed for cancelled events (UI hints) | OI |
| Organizer/Admin management | ORGANIZER limited to owned events; global = ADMIN | OK (SOURCE); tests missing |
| Replay by revoked/other device | returns old record | DEFECT F7-03 |
Proposed minimal remediation: no change to the credential mechanism; fix F7-01/02/03 only.
