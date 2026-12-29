// Forge's browser mappings disable Node built-ins in Metro/Hermes.
import forge from "node-forge";

const UUID = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;

export interface PublicRsaJwk {
  kid?: string;
  kty: string;
  n: string;
  e: string;
  alg?: string;
  use?: string;
}

export interface PinnedBundleKey {
  kid: string;
  jwk: PublicRsaJwk;
  fingerprint: string;
}

export interface BundleQrKey {
  kid: string;
  status?: string;
  verifyUntil?: number;
  jwk: PublicRsaJwk;
}

export interface TrustBundle {
  designationId: string;
  eventId: string;
  deviceId: string;
  authorityEpoch: number;
  snapshotVersion?: number;
  notBefore: number;
  notAfter: number;
  qrKeys: BundleQrKey[];
  deniedTicketIds?: string[];
}

export interface QrClaims {
  ticketId: string;
  eventId: string;
  ticketTypeId: string;
  validFrom: number;
  validUntil: number;
  maxEntries: number;
}

export type QrVerdict =
  | { verdict: "VALID"; claims: QrClaims }
  | {
      verdict:
        | "MALFORMED"
        | "UNKNOWN_KID"
        | "KEY_REVOKED"
        | "KEY_EXPIRED"
        | "INVALID_SIGNATURE"
        | "BAD_CLAIMS";
      claims?: undefined;
    };

export const ClockState = {
  UNCALIBRATED: "UNCALIBRATED",
  CALIBRATED: "CALIBRATED",
  CALIBRATION_LOST: "CALIBRATION_LOST",
  UNCERTAIN: "UNCERTAIN",
  LEASE_EXPIRED: "LEASE_EXPIRED",
} as const;

export type ClockStateValue = (typeof ClockState)[keyof typeof ClockState];

export interface ClockSnapshot {
  state: ClockStateValue;
  estimateMs?: number;
  uncertaintyMs?: number;
}

export const Decision = {
  PROVISIONAL_ADMIT: "PROVISIONAL_ADMIT",
  PROVISIONAL_DENY: "PROVISIONAL_DENY",
  NO_DECISION: "NO_DECISION",
} as const;

export type DecisionValue = (typeof Decision)[keyof typeof Decision];

export interface ProvisionalVerdict {
  decision: DecisionValue;
  reason: string;
}

export interface OfflineAuthority {
  designationId: string;
  eventId: string;
  deviceId?: string;
  epoch: number;
  state: string;
}

export const CLOCK_PARAMS = Object.freeze({
  offlineWindowMs: 30 * 60_000,
  acceptUncertaintyMs: 2_000,
  maxUncertaintyMs: 5_000,
  discontinuityMs: 2_000,
  timerResolutionMs: 100,
  driftPpm: 200,
});

function defaultMono() {
  return typeof globalThis.performance?.now === "function"
    ? globalThis.performance.now()
    : Date.now();
}

export class ServerClock {
  private readonly p: typeof CLOCK_PARAMS;
  private readonly wall: () => number;
  private readonly mono: () => number;
  private cal: {
    s: number;
    m: number;
    uCal: number;
    contactMono: number;
  } | null = null;
  private lost = false;
  private absorbed = 0;
  private lastWall: number | null = null;
  private lastMono: number | null = null;

  constructor({
    wall = () => Date.now(),
    mono = defaultMono,
    params = CLOCK_PARAMS,
  }: {
    wall?: () => number;
    mono?: () => number;
    params?: typeof CLOCK_PARAMS;
  } = {}) {
    this.p = params;
    this.wall = wall;
    this.mono = mono;
  }

  calibrate({
    serverTimeMs,
    sentMono,
    receivedMono,
  }: {
    serverTimeMs: number;
    sentMono: number;
    receivedMono: number;
  }) {
    const rtt = receivedMono - sentMono;
    if (!Number.isFinite(serverTimeMs) || !Number.isFinite(rtt) || rtt < 0)
      return { accepted: false, reason: "BAD_SAMPLE" };
    const uCal = rtt / 2 + this.p.timerResolutionMs;
    if (uCal > this.p.acceptUncertaintyMs)
      return { accepted: false, reason: "UNCERTAINTY_TOO_HIGH", uCal };
    const sample = {
      s: serverTimeMs + rtt / 2,
      m: receivedMono,
      uCal,
      contactMono: receivedMono,
    };
    if (!this.cal || this.lost || this.uAt(this.cal, receivedMono) >= uCal) {
      this.cal = sample;
    } else {
      this.cal.contactMono = receivedMono;
    }
    this.lost = false;
    this.absorbed = 0;
    this.lastWall = this.wall();
    this.lastMono = receivedMono;
    return { accepted: true, uCal };
  }

  private uAt(cal: { m: number; uCal: number }, m: number) {
    return cal.uCal + (this.p.driftPpm / 1e6) * (m - cal.m) + this.absorbed;
  }

  checkDiscontinuity() {
    if (!this.cal || this.lastWall === null || this.lastMono === null) return;
    const m = this.mono();
    const w = this.wall();
    const d = w - this.lastWall - (m - this.lastMono);
    if (Math.abs(d) > this.p.discontinuityMs) this.lost = true;
    this.lastWall = w;
    this.lastMono = m;
  }

  now(): ClockSnapshot {
    this.checkDiscontinuity();
    const m = this.mono();
    if (!this.cal) return { state: ClockState.UNCALIBRATED };
    if (this.lost) return { state: ClockState.CALIBRATION_LOST };
    const u = this.uAt(this.cal, m);
    const e = this.cal.s + (m - this.cal.m);
    if (m - this.cal.contactMono > this.p.offlineWindowMs)
      return { state: ClockState.LEASE_EXPIRED, estimateMs: e, uncertaintyMs: u };
    if (u > this.p.maxUncertaintyMs)
      return { state: ClockState.UNCERTAIN, estimateMs: e, uncertaintyMs: u };
    return { state: ClockState.CALIBRATED, estimateMs: e, uncertaintyMs: u };
  }
}

function decodeBase64Url(value: string): string {
  if (typeof value !== "string" || !/^[A-Za-z0-9_-]*$/.test(value))
    throw new Error("BAD_B64");
  const base64 = value.replace(/-/g, "+").replace(/_/g, "/");
  return forge.util.decode64(
    base64.padEnd(Math.ceil(base64.length / 4) * 4, "="),
  );
}

function decodeJson(part: string): Record<string, unknown> {
  return JSON.parse(forge.util.decodeUtf8(decodeBase64Url(part)));
}

function verifyRsaSha256(
  jwk: PublicRsaJwk,
  signingInput: string,
  signatureB64u: string,
): boolean {
  if (!jwk || jwk.kty !== "RSA" || !jwk.n || !jwk.e) return false;
  const bigInt = (value: string) =>
    new forge.jsbn.BigInteger(
      forge.util.bytesToHex(decodeBase64Url(value)),
      16,
    );
  const sigBytes = decodeBase64Url(signatureB64u);
  const key = forge.pki.setRsaPublicKey(bigInt(jwk.n), bigInt(jwk.e));
  const digest = forge.md.sha256.create();
  digest.update(signingInput, "utf8");
  try {
    return key.verify(digest.digest().getBytes(), sigBytes);
  } catch {
    return false;
  }
}

function stripPrivateFields(jwk: Record<string, unknown>): PublicRsaJwk {
  const pub: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(jwk)) {
    if (!["d", "p", "q", "dp", "dq", "qi"].includes(k)) pub[k] = v;
  }
  return pub as unknown as PublicRsaJwk;
}

/** RFC 7638 SHA-256 thumbprint of an RSA public JWK (lower-case hex). */
export function jwkFingerprint(jwk: Partial<PublicRsaJwk> | null | undefined) {
  if (!jwk || jwk.kty !== "RSA" || !jwk.n || !jwk.e) throw new Error("BAD_KEY");
  const canonical = `{"e":"${jwk.e}","kty":"RSA","n":"${jwk.n}"}`;
  const md = forge.md.sha256.create();
  md.update(canonical, "utf8");
  return md.digest().toHex();
}

export function sha256Hex(value: string): string {
  const md = forge.md.sha256.create();
  md.update(value, "utf8");
  return md.digest().toHex();
}

export function parsePins(
  keysText: string,
  fingerprintsText: string,
):
  | { ok: true; pins: PinnedBundleKey[] }
  | { ok: false; reason: string; kid?: string } {
  let parsed: unknown;
  try {
    parsed = JSON.parse(keysText);
  } catch {
    return { ok: false, reason: "NO_PINNED_KEY" };
  }
  const list = Array.isArray(parsed) ? parsed : [parsed];
  const given = new Set(
    String(fingerprintsText || "")
      .toLowerCase()
      .split(/[\s,;:]+/)
      .filter(Boolean),
  );
  if (!given.size) return { ok: false, reason: "FINGERPRINT_REQUIRED" };
  const pins: PinnedBundleKey[] = [];
  for (const raw of list) {
    if (!raw || typeof raw !== "object")
      return { ok: false, reason: "NO_PINNED_KEY" };
    const jwk = raw as Record<string, unknown>;
    if (typeof jwk.kid !== "string" || !jwk.kid)
      return { ok: false, reason: "NO_PINNED_KEY" };
    const pub = stripPrivateFields(jwk);
    let fp: string;
    try {
      fp = jwkFingerprint(pub);
    } catch {
      return { ok: false, reason: "NO_PINNED_KEY" };
    }
    if (!given.has(fp))
      return { ok: false, reason: "FINGERPRINT_MISMATCH", kid: jwk.kid };
    pins.push({ kid: jwk.kid, jwk: pub, fingerprint: fp });
  }
  return pins.length ? { ok: true, pins } : { ok: false, reason: "NO_PINNED_KEY" };
}

export function verifyTrustBundle(
  jws: string,
  pinned: PinnedBundleKey | PinnedBundleKey[],
  {
    clock,
    eventId,
  }: { clock?: ClockSnapshot | null; eventId?: string } = {},
): { ok: true; bundle: TrustBundle } | { ok: false; reason: string } {
  try {
    const pins = (Array.isArray(pinned) ? pinned : [pinned]).filter(
      (p) => p?.jwk && p.kid,
    );
    if (!pins.length) return { ok: false, reason: "NO_PINNED_KEY" };
    const parts = String(jws).split(".");
    if (parts.length !== 3) return { ok: false, reason: "MALFORMED" };
    const header = decodeJson(parts[0]);
    if (header.alg !== "RS256") return { ok: false, reason: "BAD_ALG" };
    const pin = pins.find((p) => p.kid === header.kid);
    if (!pin) return { ok: false, reason: "UNKNOWN_BUNDLE_KID" };
    if (!verifyRsaSha256(pin.jwk, `${parts[0]}.${parts[1]}`, parts[2]))
      return { ok: false, reason: "BAD_SIGNATURE" };
    const payload = decodeJson(parts[1]);
    for (const field of ["designationId", "eventId", "deviceId"]) {
      const v = payload[field];
      if (typeof v !== "string" || !UUID.test(v))
        return { ok: false, reason: "MALFORMED" };
    }
    if (
      !Number.isInteger(payload.authorityEpoch) ||
      !Number.isFinite(payload.notBefore) ||
      !Number.isFinite(payload.notAfter) ||
      !Array.isArray(payload.qrKeys)
    )
      return { ok: false, reason: "MALFORMED" };
    const bundle = payload as unknown as TrustBundle;
    if (
      eventId &&
      bundle.eventId.toLowerCase() !== eventId.toLowerCase()
    )
      return { ok: false, reason: "WRONG_EVENT" };
    if (!clock || !Number.isFinite(clock.estimateMs))
      return { ok: false, reason: "NO_TRUSTED_CLOCK" };
    const u = clock.uncertaintyMs ?? 0;
    if (!Number.isFinite(u) || u < 0)
      return { ok: false, reason: "NO_TRUSTED_CLOCK" };
    if (clock.estimateMs! + u >= bundle.notAfter)
      return { ok: false, reason: "BUNDLE_EXPIRED" };
    if (clock.estimateMs! - u < bundle.notBefore)
      return { ok: false, reason: "BUNDLE_NOT_YET_VALID" };
    return { ok: true, bundle };
  } catch {
    return { ok: false, reason: "MALFORMED" };
  }
}

export function verifyQrWithBundle(
  payload: string,
  bundle: TrustBundle,
  { nowSec }: { nowSec?: number } = {},
): QrVerdict {
  try {
    if (typeof payload !== "string" || payload.length > 4096)
      return { verdict: "MALFORMED" };
    const parts = payload.split(".");
    if (parts.length !== 3) return { verdict: "MALFORMED" };
    const [kid, data, signature] = parts;
    const entry = bundle.qrKeys.find((k) => k.kid === kid);
    if (!entry) return { verdict: "UNKNOWN_KID" };
    if (entry.status === "REVOKED") return { verdict: "KEY_REVOKED" };
    if (
      Number.isFinite(entry.verifyUntil) &&
      Number.isFinite(nowSec) &&
      nowSec! > entry.verifyUntil!
    )
      return { verdict: "KEY_EXPIRED" };
    if (!verifyRsaSha256(entry.jwk, data, signature))
      return { verdict: "INVALID_SIGNATURE" };
    const c = decodeJson(data);
    if (
      ![c.tid, c.eid, c.tt].every(
        (v) => typeof v === "string" && UUID.test(v),
      ) ||
      !Number.isFinite(c.vf) ||
      !Number.isFinite(c.vu) ||
      (c.vu as number) <= (c.vf as number)
    )
      return { verdict: "BAD_CLAIMS" };
    return {
      verdict: "VALID",
      claims: {
        ticketId: (c.tid as string).toLowerCase(),
        eventId: (c.eid as string).toLowerCase(),
        ticketTypeId: (c.tt as string).toLowerCase(),
        validFrom: c.vf as number,
        validUntil: c.vu as number,
        maxEntries:
          Number.isInteger(c.me) && (c.me as number) > 0
            ? (c.me as number)
            : 1,
      },
    };
  } catch {
    return { verdict: "MALFORMED" };
  }
}

export function decideProvisional({
  qr,
  authority,
  clock,
  bundleOk,
  denied,
}: {
  qr: QrVerdict;
  authority: OfflineAuthority;
  clock: ClockSnapshot;
  bundleOk: boolean;
  denied?: Set<string>;
}): ProvisionalVerdict {
  if (!bundleOk)
    return { decision: Decision.NO_DECISION, reason: "NO_TRUSTED_BUNDLE" };
  switch (qr.verdict) {
    case "UNKNOWN_KID":
      return { decision: Decision.NO_DECISION, reason: "UNKNOWN_KID" };
    case "KEY_EXPIRED":
      return { decision: Decision.NO_DECISION, reason: "KEY_EXPIRED" };
    case "KEY_REVOKED":
    case "INVALID_SIGNATURE":
    case "MALFORMED":
    case "BAD_CLAIMS":
      return { decision: Decision.PROVISIONAL_DENY, reason: qr.verdict };
    case "VALID":
      break;
    default:
      return { decision: Decision.NO_DECISION, reason: "UNKNOWN_VERDICT" };
  }
  if (authority.state !== "ACTIVE")
    return { decision: Decision.NO_DECISION, reason: "AUTHORITY_NOT_ACTIVE" };
  if (qr.claims.eventId !== authority.eventId.toLowerCase())
    return { decision: Decision.PROVISIONAL_DENY, reason: "WRONG_EVENT" };
  if (
    clock.state !== ClockState.CALIBRATED ||
    !Number.isFinite(clock.estimateMs) ||
    !Number.isFinite(clock.uncertaintyMs)
  )
    return { decision: Decision.NO_DECISION, reason: clock.state };
  const t = clock.estimateMs! / 1000;
  const u = clock.uncertaintyMs! / 1000;
  const { validFrom: vf, validUntil: vu } = qr.claims;
  if (t + u < vf || t - u >= vu)
    return { decision: Decision.PROVISIONAL_DENY, reason: "EXPIRED_WINDOW" };
  if (t - u >= vf && t + u < vu) {
    if (denied?.has(qr.claims.ticketId.toLowerCase())) {
      return { decision: Decision.PROVISIONAL_DENY, reason: "TICKET_VOIDED" };
    }
    return { decision: Decision.PROVISIONAL_ADMIT, reason: "INSIDE_WINDOW" };
  }
  return { decision: Decision.NO_DECISION, reason: "NEAR_BOUNDARY" };
}
