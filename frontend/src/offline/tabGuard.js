// WP08-D: multi-tab scanner role. Web Locks is an AID (D-B08-28 conditional); correctness is guaranteed by IndexedDB unique keys.
// Modes: PRIMARY (may scan offline), SECONDARY (another tab holds the role: no new provisional admission here),
// DEGRADED (Web Locks unsupported: explicit, UI must warn; queue integrity still guaranteed by unique keys).
export const ROLE_LOCK = 'gate-keep-scanner-writer';
export async function acquireScannerRole({ locks = globalThis.navigator?.locks, name = ROLE_LOCK } = {}) {
  if (!locks || typeof locks.request !== 'function') return { mode: 'DEGRADED', reason: 'WEB_LOCKS_UNSUPPORTED', release() {} };
  return new Promise((resolve, reject) => {
    locks.request(name, { ifAvailable: true }, (lock) => {
      if (!lock) { resolve({ mode: 'SECONDARY', release() {} }); return undefined; }
      return new Promise((releaseLock) => resolve({ mode: 'PRIMARY', release: () => releaseLock() }));
    }).catch(reject);
  });
}
/** Wait (without polling) until the role becomes available, e.g. after the primary tab closes. */
export function waitForScannerRole({ locks = globalThis.navigator?.locks, name = ROLE_LOCK } = {}) {
  if (!locks?.request) return Promise.resolve({ mode: 'DEGRADED', reason: 'WEB_LOCKS_UNSUPPORTED', release() {} });
  return new Promise((resolve, reject) => {
    locks.request(name, (lock) => new Promise((releaseLock) => resolve({ mode: lock ? 'PRIMARY' : 'SECONDARY', release: () => releaseLock() }))).catch(reject);
  });
}
