import type { CheckinSubmission } from '../api/checkin';

/**
 * Durable offline queue for check-in scans, backed by IndexedDB (survives reloads/crashes, unlike
 * an in-memory array or sessionStorage). Each entry already carries its own client-generated
 * idempotencyKey, so re-sending after a flaky-network retry can never double-count a scan -
 * the server returns the original outcome for a replayed key.
 */

const DB_NAME = 'ticketing-checkin';
const STORE = 'queue';

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, 1);
    request.onupgradeneeded = () => {
      request.result.createObjectStore(STORE, { keyPath: 'idempotencyKey' });
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

function run<T>(mode: IDBTransactionMode, fn: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return openDb().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const tx = db.transaction(STORE, mode);
        const req = fn(tx.objectStore(STORE));
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => reject(req.error);
        tx.oncomplete = () => db.close();
      }),
  );
}

export function enqueue(submission: CheckinSubmission): Promise<void> {
  return run('readwrite', (s) => s.put(submission)).then(() => undefined);
}

export function listQueued(): Promise<CheckinSubmission[]> {
  return run('readonly', (s) => s.getAll() as IDBRequest<CheckinSubmission[]>).then((all) =>
    all.sort((a, b) => a.clientCheckinAt.localeCompare(b.clientCheckinAt)),
  );
}

export function remove(idempotencyKey: string): Promise<void> {
  return run('readwrite', (s) => s.delete(idempotencyKey)).then(() => undefined);
}
