// WP08-B: durable IndexedDB queue. Native IndexedDB only. Correctness comes from transactions and unique keys, not locks.
export const DB_NAME = 'gate-keep-offline';
export const DB_VERSION = 2;
export class QueueError extends Error { constructor(code, msg) { super(msg || code); this.code = code; } }

export function openQueue(idb = indexedDB, name = DB_NAME) {
  return new Promise((resolve, reject) => {
    const req = idb.open(name, DB_VERSION);
    req.onupgradeneeded = (ev) => {
      const db = req.result;
      if (ev.oldVersion < 1) {
        const o = db.createObjectStore('observations', { keyPath: 'idempotencyKey' });
        o.createIndex('seq', 'seq', { unique: true });
        o.createIndex('state', 'state');
        db.createObjectStore('meta');
      }
      if (ev.oldVersion < 2) db.createObjectStore('entries', { keyPath: 'entryKey' }); // ticketId#entryNo unique (local duplicate/maxEntries guard)
    };
    req.onsuccess = () => resolve(new Queue(req.result));
    req.onerror = () => reject(new QueueError('OPEN_FAILED', String(req.error)));
    req.onblocked = () => reject(new QueueError('OPEN_BLOCKED'));
  });
}
const done = (tx) => new Promise((res, rej) => { tx.oncomplete = () => res(); tx.onabort = () => rej(tx.error || new QueueError('TX_ABORT')); tx.onerror = () => {}; });
const rq = (r) => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });

export class Queue {
  constructor(db) { this.db = db; }
  close() { this.db.close(); }
  /**
   * Atomically: allocate seq, (ADMISSION only) reserve entry slot ticket#n (n<=maxEntries), insert observation.
   * Resolves ONLY after the transaction completed (commit-before-display, I-IDB-1).
   * Throws QueueError: DUPLICATE_KEY | ENTRIES_EXHAUSTED | QUOTA | TX_ABORT.
   */
  async enqueue(obs) {
    const tx = this.db.transaction(['observations', 'entries', 'meta'], 'readwrite');
    const finished = done(tx);
    let outcome;
    try {
      const meta = tx.objectStore('meta'); const obsS = tx.objectStore('observations');
      if (await rq(obsS.get(obs.idempotencyKey))) { outcome = { duplicate: true }; tx.abort(); }
      else {
        const seq = ((await rq(meta.get('seq'))) ?? 0) + 1;
        if (obs.kind === 'ADMISSION') {
          const max = obs.maxEntries ?? 1; let n = 1;
          while (n <= max && await rq(tx.objectStore('entries').get(`${obs.ticketId}#${n}`))) n++;
          if (n > max) { outcome = { exhausted: true }; tx.abort(); }
          else await rq(tx.objectStore('entries').add({ entryKey: `${obs.ticketId}#${n}`, idempotencyKey: obs.idempotencyKey }));
          obs = { ...obs, entryNo: n };
        }
        if (!outcome) { meta.put(seq, 'seq'); await rq(obsS.add({ state: 'PENDING', attempts: 0, ...obs, seq })); outcome = { seq }; }
      }
    } catch (e) { try { tx.abort(); } catch { /* already finished */ } await finished.catch(() => {}); throw mapErr(e); }
    try { await finished; } catch (e) {
      if (outcome?.duplicate) throw new QueueError('DUPLICATE_KEY');
      if (outcome?.exhausted) throw new QueueError('ENTRIES_EXHAUSTED');
      throw mapErr(e);
    }
    return outcome;
  }
  async all() { const tx = this.db.transaction('observations'); const r = await rq(tx.objectStore('observations').getAll()); await done(tx); return r; }
  /** Atomic state replacement for a list of records (e.g. PENDING->SENDING before network, or results after). */
  async putAll(records) {
    const tx = this.db.transaction('observations', 'readwrite'); const f = done(tx);
    for (const r of records) tx.objectStore('observations').put(r);
    await f;
  }
  /** On start: SENDING -> PENDING (outcome unknown after crash). Returns count. */
  async recover() {
    const tx = this.db.transaction('observations', 'readwrite'); const f = done(tx); let n = 0;
    const all = await rq(tx.objectStore('observations').getAll());
    for (const r of all) if (r.state === 'SENDING') { tx.objectStore('observations').put({ ...r, state: 'PENDING', lastError: 'RECOVERED_AFTER_RESTART' }); n++; }
    await f; return n;
  }
  /** Explicit removal of ACKED items with a server outcome only. Never driven by a watermark. */
  async pruneAcked(keys) {
    const tx = this.db.transaction('observations', 'readwrite'); const f = done(tx); let n = 0;
    for (const k of keys) { const r = await rq(tx.objectStore('observations').get(k)); if (r?.state === 'ACKED' && r.serverOutcome) { tx.objectStore('observations').delete(k); n++; } }
    await f; return n;
  }
}
function mapErr(e) {
  if (e instanceof QueueError) return e;
  if (e?.name === 'QuotaExceededError') return new QueueError('QUOTA', e.message);
  if (e?.name === 'ConstraintError') return new QueueError('DUPLICATE_KEY', e.message);
  return new QueueError(e?.name || 'TX_ABORT', e?.message);
}
