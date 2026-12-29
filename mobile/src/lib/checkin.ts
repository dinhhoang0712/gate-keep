import * as Crypto from "expo-crypto";
import { getNetworkStateAsync } from "expo-network";
import { ApiError, request } from "./api";
import {
  ClockState,
  Decision,
  ServerClock,
  decideProvisional,
  parsePins,
  sha256Hex,
  verifyQrWithBundle,
  verifyTrustBundle,
  type ClockStateValue,
  type OfflineAuthority,
  type TrustBundle,
} from "./checkin-crypto";
import {
  readScanValues,
  readValue,
  withScanLock,
  writeValue,
} from "./checkin-store";
import { storage } from "./storage";

export type OfflinePhase =
  | "OFF"
  | "PREPARING"
  | "READY"
  | "DEGRADED"
  | "TERMINATED";

export type OfflineItemState = "PENDING" | "SENDING" | "ACKED" | "BLOCKED";

export interface Scan {
  device: string;
  mode?: "ONLINE" | "OFFLINE";
  outcome: string;
  ticketId?: string;
  eventId?: string;
  maxEntries?: number;
  entryNo?: number;
  qrPayload?: string;
  idempotencyKey: string;
  clientCheckinAt: string;
  pending: boolean;
  provisional?: boolean;
  serverReceivedAt?: string;
  detail?: string;
  localOutcome?: string;
  designationId?: string;
  authorityEpoch?: number;
  seq?: number;
  kind?: "ADMISSION" | "OBSERVATION";
  localDecision?: string;
  localReason?: string;
  syncState?: OfflineItemState;
  lastError?: string;
  attempts?: number;
  nextAttemptAt?: number;
}

export interface OfflineStatus {
  phase: OfflinePhase;
  reason: string;
  authority: OfflineAuthority | null;
  clockState: ClockStateValue;
  leaseNotAfter: string | null;
  notice: string | null;
  lastSyncError: string | null;
  queue: {
    pending: number;
    sending: number;
    acked: number;
    blocked: number;
    total: number;
  };
  provisional: true;
}

const TERMINAL_OUTCOMES = new Set([
  "ACCEPTED",
  "DUPLICATE",
  "INVALID_SIGNATURE",
  "EXPIRED_WINDOW",
  "TICKET_VOIDED",
  "EVENT_CANCELLED",
  "EVENT_NOT_ACTIVE",
  "WRONG_EVENT",
  "DEVICE_REVOKED",
  "AUTHORITY_EXPIRED",
  "NOT_AUTHORIZED",
  "RECORDED",
]);

const BATCH_MAX = 500;

interface ActiveSession {
  device: string;
  phase: OfflinePhase;
  reason: string;
  authority: OfflineAuthority | null;
  bundle: TrustBundle | null;
  denied: Set<string>;
  clock: ServerClock;
  leaseNotAfter: string | null;
  notice: string | null;
  lastSyncError: string | null;
}

let activeSession: ActiveSession | null = null;

function monoNow() {
  return typeof globalThis.performance?.now === "function"
    ? globalThis.performance.now()
    : Date.now();
}

function emptyStatus(
  scans: Scan[] = [],
  phase: OfflinePhase = "OFF",
  reason = "NOT_PREPARED",
): OfflineStatus {
  const offlineItems = scans.filter((s) => s.mode === "OFFLINE");
  const count = (st: OfflineItemState) =>
    offlineItems.filter((s) => (s.syncState || (s.pending ? "PENDING" : "ACKED")) === st)
      .length;
  return {
    phase,
    reason,
    authority: null,
    clockState: ClockState.UNCALIBRATED,
    leaseNotAfter: null,
    notice: null,
    lastSyncError: null,
    queue: {
      pending: count("PENDING"),
      sending: count("SENDING"),
      acked: count("ACKED"),
      blocked: count("BLOCKED"),
      total: offlineItems.length,
    },
    provisional: true,
  };
}

export const fingerprint = (key: string) =>
  Crypto.digestStringAsync(Crypto.CryptoDigestAlgorithm.SHA256, key);

const save = (scan: Scan) =>
  writeValue(`scan.${scan.idempotencyKey}`, JSON.stringify(scan));

async function allScans(): Promise<Scan[]> {
  return (await readScanValues()).map((value) => JSON.parse(value));
}

async function nextSeq(device: string, designationId: string): Promise<number> {
  const key = `seq.${device}.${designationId}`;
  const raw = await readValue(key);
  const current = raw ? Number(raw) : 0;
  const next = Number.isSafeInteger(current) && current >= 0 ? current + 1 : 1;
  await writeValue(key, String(next));
  return next;
}

function deterministicBatchId(keys: string[]): string {
  const h = sha256Hex(keys.join(","));
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-4${h.slice(13, 16)}-8${h.slice(17, 20)}-${h.slice(20, 32)}`;
}

function backoffMs(attempts: number): number {
  const exp = Math.min(60_000, 1_000 * 2 ** Math.max(0, attempts - 1));
  return Math.round(exp * 0.75);
}

// Preserve the previous app's single unconfirmed scan, including its idempotency key.
export async function migratePending() {
  return withScanLock(async () => {
    const value = await storage.get("eventpass.pending-scan");
    if (!value) return;
    const old = JSON.parse(value);
    await save({
      ...old.body,
      mode: "ONLINE",
      device: old.device,
      pending: true,
      outcome: "PENDING",
    });
    await storage.remove("eventpass.pending-scan");
  });
}

export async function historyFor(key: string) {
  const device = await fingerprint(key);
  return (await allScans())
    .filter((scan) => scan.device === device)
    .sort((a, b) => b.clientCheckinAt.localeCompare(a.clientCheckinAt));
}

export function clearOfflineSession() {
  activeSession = null;
}

function unavailableReason(
  session: ActiveSession,
  clock: ReturnType<ServerClock["now"]>,
): string | null {
  if (clock.state !== ClockState.CALIBRATED) return clock.state;
  const latest = (clock.estimateMs ?? 0) + (clock.uncertaintyMs ?? 0);
  const leaseMs = session.leaseNotAfter ? Date.parse(session.leaseNotAfter) : NaN;
  if (!Number.isFinite(leaseMs) || latest >= leaseMs) return "LEASE_EXPIRED";
  if (session.bundle && latest >= session.bundle.notAfter)
    return "BUNDLE_EXPIRED";
  return null;
}

export async function getOfflineStatus(key: string): Promise<OfflineStatus> {
  if (!key.trim()) return emptyStatus();
  const device = await fingerprint(key.trim());
  const scans = (await allScans()).filter((s) => s.device === device);
  if (!activeSession || activeSession.device !== device) {
    return emptyStatus(scans);
  }
  const clock = activeSession.clock.now();
  let { phase, reason } = activeSession;
  const unavailable =
    phase === "READY" ? unavailableReason(activeSession, clock) : null;
  if (unavailable) {
    phase = "DEGRADED";
    reason = unavailable;
  }
  const offlineItems = scans.filter((s) => s.mode === "OFFLINE");
  const count = (st: OfflineItemState) =>
    offlineItems.filter((s) => s.syncState === st).length;
  return {
    phase,
    reason,
    authority: activeSession.authority,
    clockState: clock.state,
    leaseNotAfter: activeSession.leaseNotAfter,
    notice: activeSession.notice,
    lastSyncError: activeSession.lastSyncError,
    queue: {
      pending: count("PENDING"),
      sending: count("SENDING"),
      acked: count("ACKED"),
      blocked: count("BLOCKED"),
      total: offlineItems.length,
    },
    provisional: true,
  };
}

async function leaseRequest(
  deviceKey: string,
  designationId: string,
  authorityEpoch: number,
  clock: ServerClock,
): Promise<{ ok: true; leaseNotAfter: string | null } | { ok: false; reason: string; terminal?: boolean }> {
  const sentMono = monoNow();
  try {
    const res = await request<{
      state: string;
      epoch: number;
      leaseNotAfter?: string;
      serverTime: string;
      leaseGranted: boolean;
      reason?: string;
    }>("/api/checkin/offline/lease", {
      method: "POST",
      deviceKey,
      body: { designationId, authorityEpoch },
    });
    const receivedMono = monoNow();
    if (!res.leaseGranted) {
      return {
        ok: false,
        reason: res.reason || `AUTHORITY_${res.state}`,
        terminal: true,
      };
    }
    if (!res.leaseNotAfter || !Number.isFinite(Date.parse(res.leaseNotAfter))) {
      return { ok: false, reason: "INVALID_LEASE" };
    }
    const cal = clock.calibrate({
      serverTimeMs: Date.parse(res.serverTime),
      sentMono,
      receivedMono,
    });
    if (!cal.accepted) {
      return { ok: false, reason: "NO_TRUSTED_CLOCK" };
    }
    return { ok: true, leaseNotAfter: res.leaseNotAfter };
  } catch (error) {
    if (error instanceof ApiError) {
      const terminal = error.status === 401 || error.status === 403;
      return {
        ok: false,
        reason: error.code || `HTTP_${error.status}`,
        terminal,
      };
    }
    return { ok: false, reason: "NETWORK" };
  }
}

export async function prepareOffline(
  deviceKey: string,
  keysText: string,
  fingerprintsText: string,
): Promise<OfflineStatus> {
  const trimmedKey = deviceKey.trim();
  const device = await fingerprint(trimmedKey);
  const parsed = parsePins(keysText, fingerprintsText);
  if (!parsed.ok) {
    activeSession = {
      device,
      phase: "OFF",
      reason: parsed.reason,
      authority: null,
      bundle: null,
      denied: new Set(),
      clock: new ServerClock(),
      leaseNotAfter: null,
      notice: null,
      lastSyncError: null,
    };
    return getOfflineStatus(trimmedKey);
  }
  const clock = new ServerClock();
  const session: ActiveSession = {
    device,
    phase: "PREPARING",
    reason: "PREPARING",
    authority: null,
    bundle: null,
    denied: new Set(),
    clock,
    leaseNotAfter: null,
    notice: null,
    lastSyncError: null,
  };
  activeSession = session;

  try {
    const authRes = await request<{ authority?: OfflineAuthority | null }>(
      "/api/checkin/offline/authority",
      { method: "POST", deviceKey: trimmedKey },
    );
    const open = authRes?.authority;
    if (!open) {
      session.phase = "OFF";
      session.reason = "NO_AUTHORITY";
      return getOfflineStatus(trimmedKey);
    }
    if (open.state !== "ACTIVE") {
      session.phase = "OFF";
      session.reason = `AUTHORITY_${open.state}`;
      return getOfflineStatus(trimmedKey);
    }
    const lease = await leaseRequest(
      trimmedKey,
      open.designationId,
      open.epoch,
      clock,
    );
    if (!lease.ok) {
      session.phase = "OFF";
      session.reason = lease.reason;
      return getOfflineStatus(trimmedKey);
    }
    const bundleRes = await request<{
      bundle?: string;
      snapshotVersion?: number;
      notAfter?: string;
    }>("/api/checkin/offline/bundle", {
      method: "POST",
      deviceKey: trimmedKey,
      body: { designationId: open.designationId, authorityEpoch: open.epoch },
    });
    if (!bundleRes?.bundle) {
      session.phase = "OFF";
      session.reason = "MISSING_BUNDLE";
      return getOfflineStatus(trimmedKey);
    }
    const verdict = verifyTrustBundle(bundleRes.bundle, parsed.pins, {
      clock: clock.now(),
      eventId: open.eventId,
    });
    if (!verdict.ok) {
      session.phase = "OFF";
      session.reason = verdict.reason;
      return getOfflineStatus(trimmedKey);
    }
    if (
      verdict.bundle.designationId.toLowerCase() !==
        open.designationId.toLowerCase() ||
      verdict.bundle.authorityEpoch !== open.epoch
    ) {
      session.phase = "OFF";
      session.reason = "BUNDLE_AUTHORITY_MISMATCH";
      return getOfflineStatus(trimmedKey);
    }
    session.authority = {
      designationId: open.designationId,
      eventId: open.eventId,
      deviceId: verdict.bundle.deviceId,
      epoch: open.epoch,
      state: "ACTIVE",
    };
    session.bundle = verdict.bundle;
    session.denied = new Set(
      (verdict.bundle.deniedTicketIds || []).map((t) => t.toLowerCase()),
    );
    session.leaseNotAfter = lease.leaseNotAfter;
    session.phase = "READY";
    session.reason = "READY";

    // Crash recovery: any SENDING offline items for this device go back to PENDING.
    await withScanLock(async () => {
      const scans = await allScans();
      for (const s of scans) {
        if (
          s.device === device &&
          s.mode === "OFFLINE" &&
          s.syncState === "SENDING"
        ) {
          await save({
            ...s,
            syncState: "PENDING",
            lastError: "RECOVERED_AFTER_RESTART",
          });
        }
      }
    });
  } catch (error) {
    session.phase = "OFF";
    session.reason =
      error instanceof ApiError
        ? error.code || `HTTP_${error.status}`
        : "NETWORK";
  }
  return getOfflineStatus(trimmedKey);
}

export async function heartbeatOffline(
  deviceKey: string,
): Promise<OfflineStatus> {
  const trimmedKey = deviceKey.trim();
  const device = await fingerprint(trimmedKey);
  if (
    !activeSession ||
    activeSession.device !== device ||
    !activeSession.authority
  ) {
    return getOfflineStatus(trimmedKey);
  }
  const res = await leaseRequest(
    trimmedKey,
    activeSession.authority.designationId,
    activeSession.authority.epoch,
    activeSession.clock,
  );
  if (res.ok) {
    activeSession.leaseNotAfter = res.leaseNotAfter;
  } else if (res.terminal) {
    activeSession.phase = "TERMINATED";
    activeSession.reason = res.reason;
    activeSession.notice = `AUTHORITY_TERMINATED:${res.reason}`;
  }
  return getOfflineStatus(trimmedKey);
}

function confirmed(scan: Scan, response: Partial<Scan>): Scan {
  if (
    !response ||
    typeof response.outcome !== "string" ||
    !response.serverReceivedAt
  )
    throw new Error(
      "Phản hồi soát vé không hợp lệ. Giữ lại lượt quét để đồng bộ.",
    );
  return {
    ...scan,
    ticketId: response.ticketId || scan.ticketId,
    outcome: response.outcome,
    entryNo: response.entryNo,
    detail: response.detail,
    serverReceivedAt: response.serverReceivedAt,
    pending: false,
    provisional: false,
    localOutcome: scan.localDecision || scan.outcome,
    qrPayload: undefined,
  };
}

async function runOfflineDecision(
  session: ActiveSession,
  payload: string,
  idempotencyKey: string,
  previous: Scan[],
  originalClientCheckinAt?: string,
): Promise<Scan> {
  const authority = session.authority!;
  const bundle = session.bundle!;
  const clockSnap = session.clock.now();
  const qr = verifyQrWithBundle(payload, bundle, {
    nowSec: clockSnap.estimateMs ? clockSnap.estimateMs / 1000 : undefined,
  });
  const unavailable = unavailableReason(session, clockSnap);
  let verdict = unavailable
    ? { decision: Decision.NO_DECISION, reason: unavailable }
    : decideProvisional({
        qr,
        authority,
        clock: clockSnap,
        bundleOk: true,
        denied: session.denied,
      });
  const ticketId = qr.claims?.ticketId;
  const maxEntries = qr.claims?.maxEntries ?? 1;

  if (verdict.decision === Decision.PROVISIONAL_ADMIT && ticketId) {
    const sameTicket = previous.filter(
      (s) =>
        s.ticketId &&
        s.ticketId.toLowerCase() === ticketId.toLowerCase() &&
        s.idempotencyKey !== idempotencyKey,
    );
    const localAdmits = sameTicket.filter(
      (s) =>
        (s.mode === "OFFLINE" &&
          s.designationId === authority.designationId &&
          s.localDecision === Decision.PROVISIONAL_ADMIT) ||
        (!s.pending && s.outcome === "ACCEPTED"),
    ).length;
    if (
      localAdmits >= maxEntries ||
      sameTicket.some((s) => !s.pending && s.outcome === "DUPLICATE")
    ) {
      verdict = {
        decision: Decision.PROVISIONAL_DENY,
        reason: "LOCAL_DUPLICATE",
      };
    } else if (
      sameTicket.some((s) => !s.pending && s.outcome === "TICKET_VOIDED")
    ) {
      verdict = {
        decision: Decision.PROVISIONAL_DENY,
        reason: "TICKET_VOIDED",
      };
    }
  }

  const kind: "ADMISSION" | "OBSERVATION" =
    verdict.decision === Decision.PROVISIONAL_ADMIT
      ? "ADMISSION"
      : "OBSERVATION";
  const seq = await nextSeq(session.device, authority.designationId);
  const scan: Scan = {
    device: session.device,
    mode: "OFFLINE",
    outcome: verdict.decision,
    detail: verdict.reason,
    ticketId,
    eventId: qr.claims?.eventId,
    maxEntries,
    qrPayload: payload,
    idempotencyKey,
    clientCheckinAt:
      originalClientCheckinAt ||
      new Date(clockSnap.estimateMs ?? Date.now()).toISOString(),
    pending: true,
    provisional: true,
    designationId: authority.designationId,
    authorityEpoch: authority.epoch,
    seq,
    kind,
    localDecision: verdict.decision,
    localReason: verdict.reason.slice(0, 40),
    syncState: "PENDING",
  };
  await save(scan);
  return scan;
}

export function submitScan(
  key: string,
  payload: string,
  options: { offlineMode?: boolean } = {},
) {
  return withScanLock(async () => {
    const trimmedKey = key.trim();
    const device = await fingerprint(trimmedKey);
    const previous = await allScans();
    const idempotencyKey = Crypto.randomUUID();
    const sessionReady =
      activeSession &&
      activeSession.device === device &&
      activeSession.phase === "READY" &&
      activeSession.authority &&
      activeSession.bundle &&
      !unavailableReason(activeSession, activeSession.clock.now())
        ? activeSession
        : null;

    const connection = await getNetworkStateAsync().catch(() => null);
    const disconnected = connection?.isConnected === false;

    if (options.offlineMode || disconnected) {
      if (sessionReady) {
        const scan = await runOfflineDecision(
          sessionReady,
          payload,
          idempotencyKey,
          previous,
        );
        return {
          scan,
          networkError: disconnected
            ? "Đang ngoại tuyến. Quyết định tạm thời đã được lưu để đồng bộ."
            : "",
        };
      }
      if (options.offlineMode) {
        throw new Error(
          "Chưa sẵn sàng soát vé ngoại tuyến. Hãy chuẩn bị ngoại tuyến với khóa ghim trước.",
        );
      }
      const pendingScan: Scan = {
        device,
        mode: "ONLINE",
        outcome: "PENDING",
        qrPayload: payload,
        idempotencyKey,
        clientCheckinAt: new Date().toISOString(),
        pending: true,
        provisional: false,
      };
      await save(pendingScan);
      return {
        scan: pendingScan,
        networkError:
          "Đang ngoại tuyến và thiết bị chưa chuẩn bị quyền ngoại tuyến. Lượt quét đã lưu ở trạng thái CHỜ ĐỒNG BỘ (chưa cho vào).",
      };
    }

    // Online path: save durable pending record first with idempotency key.
    let scan: Scan = {
      device,
      mode: "ONLINE",
      outcome: "PENDING",
      qrPayload: payload,
      idempotencyKey,
      clientCheckinAt: new Date().toISOString(),
      pending: true,
      provisional: false,
    };
    await save(scan);

    let networkError = "";
    try {
      const response = await request<Scan>("/api/checkin", {
        method: "POST",
        deviceKey: trimmedKey,
        body: {
          qrPayload: scan.qrPayload,
          idempotencyKey: scan.idempotencyKey,
          clientCheckinAt: scan.clientCheckinAt,
        },
      });
      scan = confirmed(scan, response);
      await save(scan);
      if (
        (response.outcome === "DEVICE_REVOKED" ||
          response.outcome === "DEVICE_NOT_FOUND") &&
        activeSession &&
        activeSession.device === device
      ) {
        activeSession.phase = "TERMINATED";
        activeSession.reason = response.outcome;
        activeSession.notice = `AUTHORITY_TERMINATED:${response.outcome}`;
        activeSession.lastSyncError = response.outcome;
        const queued = (await allScans()).filter(
          (s) =>
            s.device === device &&
            s.mode === "OFFLINE" &&
            (s.syncState === "PENDING" || s.syncState === "SENDING"),
        );
        for (const item of queued) {
          await save({
            ...item,
            syncState: "BLOCKED",
            pending: false,
            lastError: response.outcome,
          });
        }
      }
      return { scan, networkError: "" };
    } catch (error) {
      networkError =
        error instanceof Error ? error.message : "Không kết nối được máy chủ.";
      const isAuthFailure =
        error instanceof ApiError &&
        (error.status === 401 || error.status === 403);
      if (isAuthFailure && activeSession && activeSession.device === device) {
        activeSession.phase = "TERMINATED";
        activeSession.reason = error.code || `HTTP_${error.status}`;
        activeSession.notice = `AUTHORITY_TERMINATED:${activeSession.reason}`;
      }
      const canFallback =
        !isAuthFailure &&
        (!(error instanceof ApiError) || error.status >= 500) &&
        sessionReady;
      if (canFallback) {
        scan = await runOfflineDecision(
          sessionReady,
          payload,
          idempotencyKey,
          previous,
          scan.clientCheckinAt,
        );
      }
      return { scan, networkError };
    }
  });
}

const onlineBodyOf = (scan: Scan) => ({
  qrPayload: scan.qrPayload,
  idempotencyKey: scan.idempotencyKey,
  clientCheckinAt: scan.clientCheckinAt,
});

interface OfflineSyncResponse {
  batchId?: string;
  serverReceivedAt?: string;
  authority?: {
    state?: string;
    epoch?: number;
    leaseNotAfter?: string | null;
  };
  items?: {
    idempotencyKey: string;
    seq?: number;
    status?: "ACKED" | "RETRY" | "REJECTED";
    outcome?: string;
    error?: string;
  }[];
}

export function syncScans(key: string, options: { force?: boolean } = {}) {
  return withScanLock(async () => {
    const trimmedKey = key.trim();
    const device = await fingerprint(trimmedKey);
    const all = (await allScans()).filter((s) => s.device === device);
    const now = Date.now();
    let syncedCount = 0;

    // 1. Batch-08 offline queue sync (/api/checkin/offline/sync) grouped by (designationId, authorityEpoch)
    const offlineReady = all
      .filter(
        (s) =>
          s.mode === "OFFLINE" &&
          s.designationId &&
          Number.isInteger(s.authorityEpoch) &&
          (s.syncState === "PENDING" || s.syncState === "SENDING") &&
          (options.force || (s.nextAttemptAt ?? 0) <= now),
      )
      .sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0));

    const groups = new Map<string, Scan[]>();
    for (const item of offlineReady) {
      const gk = `${item.designationId}:${item.authorityEpoch}`;
      const list = groups.get(gk) || [];
      list.push(item);
      groups.set(gk, list);
    }

    for (const group of groups.values()) {
      for (let i = 0; i < group.length; i += BATCH_MAX) {
        const batch = group.slice(i, i + BATCH_MAX);
        const designationId = batch[0].designationId!;
        const authorityEpoch = batch[0].authorityEpoch!;
        const keys = batch.map((item) => item.idempotencyKey);
        for (const item of batch) {
          await save({ ...item, syncState: "SENDING" });
        }
        try {
          const res = await request<OfflineSyncResponse>(
            "/api/checkin/offline/sync",
            {
              method: "POST",
              deviceKey: trimmedKey,
              body: {
                batchId: deterministicBatchId(keys),
                designationId,
                authorityEpoch,
                closing: false,
                items: batch.map((item) => ({
                  idempotencyKey: item.idempotencyKey,
                  seq: item.seq,
                  kind: item.kind || "OBSERVATION",
                  localDecision: item.localDecision || item.outcome,
                  localReason: item.localReason || item.detail || "OFFLINE",
                  qrPayload: item.qrPayload,
                  clientCheckinAt: item.clientCheckinAt,
                })),
              },
            },
          );
          const byKey = new Map(
            (res?.items || []).map((r) => [r.idempotencyKey, r]),
          );
          for (const item of batch) {
            const r = byKey.get(item.idempotencyKey);
            if (r && !r.error && r.outcome && TERMINAL_OUTCOMES.has(r.outcome)) {
              await save({
                ...item,
                outcome: r.outcome,
                localOutcome: item.localDecision || item.outcome,
                serverReceivedAt: res.serverReceivedAt || new Date().toISOString(),
                pending: false,
                provisional: false,
                syncState: "ACKED",
                lastError: undefined,
                qrPayload: undefined,
              });
              syncedCount++;
            } else if (
              r?.status === "REJECTED" ||
              r?.error === "CHECKIN_REQUEST_CONFLICT" ||
              r?.error === "OFFLINE_SEQ_CONFLICT"
            ) {
              await save({
                ...item,
                syncState: "BLOCKED",
                pending: false,
                lastError: r.error || "REJECTED",
                attempts: (item.attempts ?? 0) + 1,
              });
            } else {
              const attempts = (item.attempts ?? 0) + 1;
              await save({
                ...item,
                syncState: "PENDING",
                attempts,
                nextAttemptAt: now + backoffMs(attempts),
                lastError:
                  r?.error || (r ? "UNKNOWN_OUTCOME" : "MISSING_IN_RESPONSE"),
              });
            }
          }
          if (activeSession && activeSession.device === device) {
            const authState = res?.authority?.state;
            if (authState === "REVOKED" || authState === "EXPIRED") {
              const code =
                authState === "REVOKED"
                  ? "AUTHORITY_REVOKED"
                  : "AUTHORITY_EXPIRED";
              activeSession.phase = "TERMINATED";
              activeSession.reason = code;
              activeSession.notice = `AUTHORITY_TERMINATED:${code}`;
              activeSession.lastSyncError = code;
            } else {
              activeSession.lastSyncError = null;
            }
          }
        } catch (error) {
          if (
            error instanceof ApiError &&
            (error.status === 401 || error.status === 403)
          ) {
            const code = error.code || `HTTP_${error.status}`;
            for (const item of batch) {
              await save({
                ...item,
                syncState: "BLOCKED",
                pending: false,
                lastError: code,
              });
            }
            if (activeSession && activeSession.device === device) {
              activeSession.phase = "TERMINATED";
              activeSession.reason = code;
              activeSession.notice = `AUTHORITY_TERMINATED:${code}`;
              activeSession.lastSyncError = code;
            }
            throw error;
          }
          const code =
            error instanceof ApiError ? `HTTP_${error.status}` : "NETWORK";
          for (const item of batch) {
            const attempts = (item.attempts ?? 0) + 1;
            await save({
              ...item,
              syncState: "PENDING",
              attempts,
              nextAttemptAt: now + backoffMs(attempts),
              lastError: code,
            });
          }
          if (activeSession && activeSession.device === device) {
            activeSession.lastSyncError = code;
          }
          throw error;
        }
      }
    }

    // 2. Legacy / unresolved online scan retries (/api/checkin/batch)
    const onlinePending = all
      .filter((s) => s.mode !== "OFFLINE" && s.pending)
      .sort((a, b) => a.clientCheckinAt.localeCompare(b.clientCheckinAt));

    for (let i = 0; i < onlinePending.length; i += 100) {
      const batch = onlinePending.slice(i, i + 100);
      const responses = await request<Scan[]>("/api/checkin/batch", {
        method: "POST",
        deviceKey: trimmedKey,
        body: batch.map(onlineBodyOf),
      });
      if (!Array.isArray(responses) || responses.length !== batch.length)
        throw new Error("Phản hồi đồng bộ không đầy đủ. Giữ lại hàng đợi.");
      const results = batch.map((scan, index) =>
        confirmed(scan, responses[index]),
      );
      for (const scan of results) await save(scan);
      syncedCount += batch.length;
    }

    return syncedCount;
  });
}
