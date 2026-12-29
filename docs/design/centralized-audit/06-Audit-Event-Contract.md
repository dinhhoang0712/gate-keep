# 06 - Audit Event Contract (v1.0, PROPOSED)

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

Machine-readable: `docs/qa/centralized-audit/audit-event-schema.json` (JSON Schema draft-07). Fixtures: `docs/qa/centralized-audit/fixtures/{valid,invalid}`. Result of validating them is recorded in `validation-report.json` (executed with the ajv already present in `frontend/node_modules`; nothing installed).

## Envelope
| Field | Type | Rule |
|---|---|---|
| eventId | uuid | Generated once at the source, stored in the ledger, reused on every republish/replay. Identity of the audit FACT. |
| schemaVersion | string 1.x | Additive minor versions only inside v1. |
| sourceService | enum | identity-service \| ticketing-platform \| audit-service |
| sourceSeq | integer >=1 | Ledger sequence; not commit-ordered; gaps legal. |
| domain | enum | IDENTITY, CATALOG, PAYMENT, CHECKIN, OFFLINE, AUDIT |
| actor | object | type, id, authorizedRoles, roleSource. Resolved SERVER-SIDE at decision time; client-supplied claims are never copied. UNAUTHENTICATED => id null, roles null, roleSource NONE (enforced). |
| action | UPPER_SNAKE | From the catalog (doc 07) |
| resource | object | type + id (id nullable when unknown) |
| scope.eventId | uuid\|null | Business event the fact belongs to |
| outcome | enum | SUCCESS, FAILURE, DENIED, OBSERVED (device observation, never authoritative) |
| reasonCode | UPPER_SNAKE\|null | Controlled vocabulary, no free text |
| occurredAt | UTC ms 'Z' | Server decision time (source event time) |
| clientObservedAt | UTC ms 'Z'\|null | Device clock; informational; never used for ordering/authority |
| correlationId | string<=64\|null | Chain across requests/services |
| causationId | uuid\|null | eventId of the direct cause |
| requestId | string<=64\|null | One HTTP request; many events may share it. NOT the event identity. |
| before/after/metadata | flat object\|null | <=32 keys, lowercase snake_case names, values string(<=512)/integer(<=2^53-1)/boolean/null, forbidden-name pattern |
| fingerprint | hex64 | SHA-256 of canonical envelope without this member |

## Distinctions required by the brief
- **Event identity vs request identity**: `eventId` is unique per audit fact; `requestId` can repeat across the facts a request produced; idempotent replays of a request reuse the *same* eventId only when the replay is the same fact (doc 10).
- **Source event time vs ingestion time**: `occurredAt` (envelope) vs `ingested_at` (central DB). Queries sort by `occurredAt`; lag is `ingested_at - occurredAt`.

## Canonical serialization v1.1 (normative; replaces the v1.0 'sorted JSON' rule)
Input to the fingerprint is the envelope **as parsed under the strict rules below**, minus the `fingerprint` member.
1. **Strict parsing.** Reject (never repair): duplicate property names (`DUPLICATE_KEY`); trailing content; trailing commas; `NaN/Infinity`; raw control characters inside strings; nesting deeper than 8; lone UTF-16 surrogates in strings (`LONE_SURROGATE`).
2. **Numbers.** Integers only, written in decimal without leading zeros, `+`, fraction or exponent; `-0` rejected (`NUMBER_NEGATIVE_ZERO`); |n| <= 9007199254740991 (2^53-1, `NUMBER_OUT_OF_RANGE`); fractions/exponents rejected (`NUMBER_NOT_INTEGER`). No floating point is ever canonicalized.
3. **Absent vs null.** All 20 envelope members are always present; an unknown value is JSON `null`; an absent member is invalid (`ABSENT_FIELD`). Canonical output never omits a key.
4. **Timestamps.** `occurredAt` and `clientObservedAt` are strings of exactly `YYYY-MM-DDTHH:mm:ss.SSSZ` (UTC, 3 fractional digits). **Normalization is the producer's job**, performed once when the event is created: convert to UTC, **truncate (never round)** to milliseconds. The consumer never normalizes; a non-canonical value (offset, no/other fractional digits) is rejected (`TIMESTAMP_NOT_CANONICAL`) because normalizing would change the bytes that the fingerprint covers.
5. **Strings.** No Unicode normalization (NFC/NFD are different strings and give different fingerprints - by design, vector V-10). Serialization is RFC 8785: escape only `"`, `\`, and control characters U+0000..U+001F (`\b \t \n \f \r`, others `\u00xx` lowercase hex); everything else - including U+007F, U+2028, `/` and all non-ASCII/astral characters - is emitted raw as UTF-8. Input escape forms (`\u0111` vs raw `đ`) canonicalize identically (V-05a/b).
6. **Key order.** Object members sorted by UTF-16 code units (RFC 8785); envelope and controlled-object keys are additionally restricted to ASCII by the schema, so code-point and UTF-16 order coincide in production; vector V-09 proves the generic rule.
7. **Arrays** keep order; `authorizedRoles` is sorted alphabetically before serialization. No insignificant whitespace.
8. `fingerprint = lower-hex(SHA-256(UTF-8 bytes of the canonical text))`.
Normative artifacts: `audit-event-schema.json` (integer-only primitives, 3-digit UTC timestamps), `canonicalization-vectors.json` (34 vectors, accept/reject with reason codes), fixtures (6 valid incl. Unicode/escapes, 15 invalid).

### Interoperability verification
| Implementation | Status |
|---|---|
| Python reference (`canon.py`, design-phase script) | VERIFIED: produced the expected values |
| Node (`canon.js`, independent implementation, Node 20) | VERIFIED: 34/34 vectors identical (accept/reject reason, canonical text, SHA-256) |
| Java (producer/consumer in the Spring services) | **NOT_EXECUTED.** No Java compatibility is claimed. Gate: TC-AUD-043 must pass all 34 vectors (Jackson with `STRICT_DUPLICATE_DETECTION`, custom canonical writer, no new dependency without approval) before BATCH-12 accepts the fingerprint |
Future cross-checks: Java-produced envelopes verified by Node/Python and vice versa on a shared corpus including all fixtures; any new vector is added to the file first and run in all three.

## Compatibility and evolution
- Minor (`1.x`): add optional-nullable members only; consumers ignore nothing silently - an unknown member is a schema violation in v1.0 (`additionalProperties:false`), so a producer cannot emit 1.1 fields until consumers are upgraded first (**consumer-first rollout**).
- Major (`2.0`): new topic `audit.events.v2`; both consumers run in parallel; v1 stays readable.
- The fingerprint covers `schemaVersion`; the same fact re-emitted under a new version is a *different* envelope and needs an explicit migration rule, never silent re-fingerprinting.

## Sanitization
Producer builds `before/after/metadata` from per-action allowlists (doc 07); consumer re-validates (defence in depth). Forbidden: passwords, hashes, JWTs, refresh tokens, device API keys, private keys, reusable signed QR payloads, DB credentials, unnecessary personal data.

## Fixtures
Valid: admission-accepted, role-changed, device-revoked, admission-unauthenticated-rejected, offline-provisional-observation, unicode-and-escapes. Invalid: missing-event-id, bad-outcome, unknown-top-level-field, secret-key-in-metadata, token-key-in-after, timestamp-with-offset, provisional-marked-success, unauthenticated-with-roles, nested-object-in-metadata, float-in-metadata, unsafe-integer-in-metadata, absent-nullable-field, timestamp-microseconds, timestamp-no-millis, fingerprint-mismatch (semantic, caught by fingerprint recomputation, not by JSON Schema). Duplicate keys, lone surrogates, `-0` and non-canonical timestamps are covered by `canonicalization-vectors.json` because a parsed JSON document cannot express them.
