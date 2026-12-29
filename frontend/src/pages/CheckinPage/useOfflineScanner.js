// BATCH-08 WP08-F: React binding for the offline session. All decisions live in src/offline/offlineSession.js; this hook only wires lifecycle
// (device key -> session, scanner role, heartbeat, sync on reconnect) and exposes a status object. A decision made here is always PROVISIONAL.
import { useCallback, useEffect, useRef, useState } from 'react';
import { OfflineSession } from '../../offline/offlineSession.js';
import { createOfflineApi } from '../../offline/offlineApi.js';
import { openQueue } from '../../offline/queue.js';
import { parsePins } from '../../offline/pinning.js';
import { acquireScannerRole, waitForScannerRole } from '../../offline/tabGuard.js';

const HEARTBEAT_MS = 30_000, SYNC_MS = 15_000;
export const UNSUPPORTED = !(typeof indexedDB !== 'undefined' && typeof crypto?.subtle !== 'undefined');

export function useOfflineScanner(deviceKey, online) {
  const sessionRef = useRef(null), roleRef = useRef(null), [status, setStatus] = useState(null), [busy, setBusy] = useState(false);
  const refresh = useCallback(async () => { if (sessionRef.current) setStatus(await sessionRef.current.status()); }, []);

  // Start/stop with the device credential. The queue (IndexedDB) deliberately survives a disconnect; the credential does not.
  useEffect(() => {
    let cancelled = false;
    let openedQueue = null;
    if (!deviceKey || UNSUPPORTED) { sessionRef.current = null; return undefined; }
    (async () => {
      try {
        const queue = await openQueue();
        if (cancelled) { queue.close(); return; }
        openedQueue = queue;
        const session = new OfflineSession({ api: createOfflineApi(deviceKey), queue });
        session.setRole('DEGRADED');
        sessionRef.current = session;
        const role = await acquireScannerRole();
        if (cancelled) { role.release(); queue.close(); openedQueue = null; return; }
        roleRef.current = role; session.setRole(role.mode);
        if (role.mode === 'PRIMARY') await session.recoverQueue();
        if (role.mode === 'SECONDARY') {
          void waitForScannerRole().then(async (r) => {
            if (cancelled) { r.release(); return; }
            roleRef.current = r; session.setRole(r.mode);
            if (r.mode === 'PRIMARY') await session.recoverQueue();
            if (!cancelled) await refresh();
          }).catch(() => { if (!cancelled) session.setRole('DEGRADED'); });
        }
        if (!cancelled) await refresh();
      } catch { setStatus({ phase: 'OFF', reason: 'STORAGE_UNAVAILABLE', queue: { pending: 0, sending: 0, acked: 0, blocked: 0, total: 0 }, provisional: true }); }
    })();
    return () => { cancelled = true; roleRef.current?.release(); roleRef.current = null; sessionRef.current = null; openedQueue?.close(); openedQueue = null; };
  }, [deviceKey, refresh]);

  // Heartbeat + synchronisation only while online and prepared.
  useEffect(() => {
    if (!deviceKey || !online) return undefined;
    const tick = async () => {
      const s = sessionRef.current; if (!s) return;
      const st = await s.status();
      if (st.authority) { await s.heartbeat(); await s.sync(); }
      await refresh();
    };
    void tick();
    const a = setInterval(() => void tick(), SYNC_MS);
    const b = setInterval(() => { void sessionRef.current?.heartbeat().then(refresh); }, HEARTBEAT_MS);
    return () => { clearInterval(a); clearInterval(b); };
  }, [deviceKey, online, refresh]);

  const prepare = useCallback(async (keysText, fingerprintsText) => {
    const s = sessionRef.current; if (!s) return;
    setBusy(true);
    try {
      const parsed = await parsePins(keysText, fingerprintsText);
      setStatus(await s.prepare(parsed.ok ? parsed.pins : null, parsed.ok ? null : parsed.reason));
    } finally { setBusy(false); }
  }, []);
  const scan = useCallback(async (payload, original) => { const s = sessionRef.current; if (!s) return null; const r = await s.scan(payload, original); await refresh(); return r; }, [refresh]);
  const syncNow = useCallback(async () => { const s = sessionRef.current; if (!s) return; setBusy(true); try { await s.sync(); await refresh(); } finally { setBusy(false); } }, [refresh]);
  return { status: deviceKey ? status : null, busy, prepare, scan, syncNow, ready: Boolean(deviceKey) && status?.phase === 'READY' };
}
