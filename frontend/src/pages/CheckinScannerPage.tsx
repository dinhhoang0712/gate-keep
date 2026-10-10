import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { submitCheckinBatch, type CheckinSubmission } from '../api/checkin';
import { ApiError } from '../api/client';
import type { CheckinResult } from '../api/types';
import { enqueue, listQueued, remove } from '../utils/offlineQueue';
import { hasCachedKeys, refreshPublicKeys, verifyScan, type LocalVerdict } from '../utils/qrVerify';

const SCANNED_HERE_KEY = 'ticketing.scannedHere';

/** How many times each ticket has been scanned on THIS device (a multi-entry pass allows several). Older builds stored
 * a plain list of ids, each meaning one scan - still understood. */
function scannedHereCounts(): Record<string, number> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(SCANNED_HERE_KEY) ?? '{}');
    if (Array.isArray(parsed)) return Object.fromEntries((parsed as string[]).map((id) => [id, 1]));
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, number>) : {};
  } catch {
    return {};
  }
}

function rememberScanned(ticketId: string): void {
  try {
    const all = scannedHereCounts();
    all[ticketId] = (all[ticketId] ?? 0) + 1;
    localStorage.setItem(SCANNED_HERE_KEY, JSON.stringify(all));
  } catch {
    // Storage unavailable: the server still catches duplicates, this is only the instant feedback.
  }
}

/** What the device can decide on its own, before (or without) a server answer. */
type LocalLabel = LocalVerdict | 'ALREADY_SCANNED_HERE';

const LOCAL_TEXT: Record<LocalLabel, { text: string; tone: 'ok' | 'warn' | 'bad' }> = {
  VALID: { text: 'Valid signature, in window - pending server confirmation', tone: 'ok' },
  ALREADY_SCANNED_HERE: { text: 'Already scanned on this device', tone: 'warn' },
  NOT_YET_VALID: { text: 'Not valid yet', tone: 'bad' },
  EXPIRED_WINDOW: { text: 'Expired', tone: 'bad' },
  INVALID_SIGNATURE: { text: 'Invalid / forged ticket', tone: 'bad' },
  UNVERIFIABLE: { text: 'Cannot verify yet (go online once to load the public key) - queued for the server', tone: 'warn' },
};

interface LocalResult {
  at: string;
  label: LocalLabel;
  ticketId?: string;
}

const DEVICE_KEY_STORAGE = 'ticketing.deviceKey';
const BATCH_SIZE = 50;
const MAX_BACKOFF_MS = 30_000;

// BarcodeDetector is not in TypeScript's DOM lib yet and is unavailable in some browsers - the
// manual paste box below is the always-available fallback, not an afterthought.
interface BarcodeDetectorLike {
  detect(source: CanvasImageSource): Promise<{ rawValue: string }[]>;
}
declare const BarcodeDetector: (new (opts: { formats: string[] }) => BarcodeDetectorLike) | undefined;

export function CheckinScannerPage() {
  const [deviceKey, setDeviceKey] = useState(() => localStorage.getItem(DEVICE_KEY_STORAGE) ?? '');
  const [online, setOnline] = useState(navigator.onLine);
  const [queued, setQueued] = useState(0);
  const [results, setResults] = useState<CheckinResult[]>([]);
  const [localResults, setLocalResults] = useState<LocalResult[]>([]);
  const [keysReady, setKeysReady] = useState(false);
  const [manual, setManual] = useState('');
  const [wedge, setWedge] = useState(() => localStorage.getItem('ticketing.wedgeMode') === '1');
  const manualRef = useRef<HTMLInputElement>(null);
  const [cameraOn, setCameraOn] = useState(false);
  const videoRef = useRef<HTMLVideoElement>(null);
  const flushing = useRef(false);
  const backoff = useRef(1000);
  const retryTimer = useRef<number>();
  const lastScan = useRef<{ value: string; at: number }>({ value: '', at: 0 });

  const refreshQueued = useCallback(() => listQueued().then((q) => setQueued(q.length)), []);

  // Sends everything queued, oldest first, in batches. A returned result - ANY outcome, including
  // DUPLICATE or INVALID_SIGNATURE - is final and dequeues the entry; only a network/server
  // failure keeps it queued for retry (safe: each entry's idempotencyKey makes a re-send a no-op).
  const flush = useCallback(async () => {
    if (flushing.current || !deviceKey) return;
    flushing.current = true;
    try {
      for (;;) {
        const batch = (await listQueued()).slice(0, BATCH_SIZE);
        if (batch.length === 0) break;
        const outcomes = await submitCheckinBatch(deviceKey, batch);
        await Promise.all(batch.map((s) => remove(s.idempotencyKey)));
        setResults((prev) => [...outcomes.reverse(), ...prev].slice(0, 20));
        backoff.current = 1000;
      }
    } catch (e) {
      const transient = e instanceof ApiError && (e.status === 0 || e.status >= 500);
      if (transient || !(e instanceof ApiError)) {
        window.clearTimeout(retryTimer.current);
        retryTimer.current = window.setTimeout(flush, backoff.current);
        backoff.current = Math.min(backoff.current * 2, MAX_BACKOFF_MS);
      }
    } finally {
      flushing.current = false;
      refreshQueued();
    }
  }, [deviceKey, refreshQueued]);

  const handleScan = useCallback(
    async (qrPayload: string) => {
      // Cameras report the same code many times per second while it stays in frame.
      const now = Date.now();
      if (qrPayload === lastScan.current.value && now - lastScan.current.at < 3000) return;
      lastScan.current = { value: qrPayload, at: now };

      // Instant, offline-capable verdict. Provisional by design: only the server can know the
      // ticket was not used on another device or voided, so the scan is queued regardless.
      const local = await verifyScan(qrPayload);
      let label: LocalLabel = local.verdict;
      if (local.verdict === 'VALID' && local.claims) {
        // A single-use ticket is spent after one scan here; a multi-entry pass after `maxEntries` (the server still decides).
        if ((scannedHereCounts()[local.claims.ticketId] ?? 0) >= local.claims.maxEntries) label = 'ALREADY_SCANNED_HERE';
        else rememberScanned(local.claims.ticketId);
      }
      setLocalResults((prev) => [{ at: new Date().toISOString(), label, ticketId: local.claims?.ticketId }, ...prev].slice(0, 10));

      const submission: CheckinSubmission = {
        qrPayload,
        idempotencyKey: crypto.randomUUID(),
        clientCheckinAt: new Date().toISOString(),
      };
      await enqueue(submission); // durable first - a crash right after a scan must not lose it
      await refreshQueued();
      flush();
    },
    [flush, refreshQueued],
  );

  useEffect(() => {
    const goOnline = () => {
      setOnline(true);
      refreshPublicKeys().then((ok) => ok && setKeysReady(true));
      flush();
    };
    const goOffline = () => setOnline(false);
    window.addEventListener('online', goOnline);
    window.addEventListener('offline', goOffline);
    hasCachedKeys().then(setKeysReady);
    if (navigator.onLine) refreshPublicKeys().then((ok) => ok && setKeysReady(true));
    refreshQueued().then(flush);
    return () => {
      window.removeEventListener('online', goOnline);
      window.removeEventListener('offline', goOffline);
      window.clearTimeout(retryTimer.current);
    };
  }, [flush, refreshQueued]);

  useEffect(() => {
    if (!cameraOn || typeof BarcodeDetector === 'undefined') return;
    const detector = new BarcodeDetector({ formats: ['qr_code'] });
    let stream: MediaStream | undefined;
    let raf = 0;
    let stopped = false;

    navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then((s) => {
      if (stopped) return s.getTracks().forEach((t) => t.stop());
      stream = s;
      const video = videoRef.current!;
      video.srcObject = s;
      video.play();
      const tick = async () => {
        if (stopped) return;
        const codes = await detector.detect(video).catch(() => []);
        if (codes[0]) handleScan(codes[0].rawValue);
        raf = requestAnimationFrame(tick);
      };
      raf = requestAnimationFrame(tick);
    });

    return () => {
      stopped = true;
      cancelAnimationFrame(raf);
      stream?.getTracks().forEach((t) => t.stop());
    };
  }, [cameraOn, handleScan]);

  function saveKey(e: FormEvent) {
    e.preventDefault();
    localStorage.setItem(DEVICE_KEY_STORAGE, deviceKey);
    flush();
  }

  function submitManual(e: FormEvent) {
    e.preventDefault();
    if (manual.trim()) handleScan(manual.trim());
    setManual('');
    if (wedge) manualRef.current?.focus();
  }

  function toggleWedge(on: boolean) {
    setWedge(on);
    try {
      localStorage.setItem('ticketing.wedgeMode', on ? '1' : '0');
    } catch {
      // not worth failing over
    }
    if (on) manualRef.current?.focus();
  }

  // Hardware scanners (USB/Bluetooth "keyboard wedge") type the code and press Enter into whatever has focus: in
  // scanner mode keep the box focused so every scan lands in it, with nothing to click between people.
  useEffect(() => {
    if (wedge) manualRef.current?.focus();
  }, [wedge]);

  const lastServer = results[0];

  return (
    <section>
      <h1>Check-in</h1>
      <p>
        Network: <strong>{online ? 'online' : 'offline - scans are queued and sent when back online'}</strong> | Queued:{' '}
        <strong>{queued}</strong> | Offline verification:{' '}
        <strong>{keysReady ? 'ready' : 'not ready - open this page online once'}</strong>
      </p>

      <form onSubmit={saveKey} className="form">
        <label>
          Device key (issued by an admin)
          <input type="password" value={deviceKey} onChange={(e) => setDeviceKey(e.target.value)} required />
        </label>
        <button type="submit">Save key</button>
      </form>

      {typeof BarcodeDetector !== 'undefined' && (
        <p>
          <button type="button" onClick={() => setCameraOn((v) => !v)}>
            {cameraOn ? 'Stop camera' : 'Start camera scan'}
          </button>
        </p>
      )}
      {cameraOn && <video ref={videoRef} muted playsInline style={{ width: '100%', maxWidth: 420 }} />}

      <label className="check">
        <input type="checkbox" checked={wedge} onChange={(e) => toggleWedge(e.target.checked)} /> Hardware scanner mode (USB / Bluetooth barcode scanner)
      </label>
      <form onSubmit={submitManual} className="form">
        <label>
          {wedge ? 'Scan a ticket (the scanner types into this box)' : 'Or paste a QR payload'}
          <input
            ref={manualRef}
            value={manual}
            onChange={(e) => setManual(e.target.value)}
            onBlur={() => wedge && window.setTimeout(() => manualRef.current?.focus(), 0)}
            autoComplete="off"
            autoCapitalize="off"
            spellCheck={false}
          />
        </label>
        <button type="submit">Check in</button>
      </form>

      {lastServer && (
        <div className={`gate-result outcome-${lastServer.outcome.toLowerCase()}`} aria-live="assertive">
          <strong>{lastServer.outcome === 'ACCEPTED' ? 'ENTRY OK' : lastServer.outcome.replace(/_/g, ' ')}</strong>
          {lastServer.entryNo && lastServer.entryNo > 1 ? <span> - entry #{lastServer.entryNo}</span> : null}
          {lastServer.detail ? <div className="muted">{lastServer.detail}</div> : null}
        </div>
      )}

      <h2>On-device result (provisional)</h2>
      <ul className="card-list">
        {localResults.map((r, i) => (
          <li key={`${r.at}-${i}`} className={`card tone-${LOCAL_TEXT[r.label].tone}`}>
            <strong>{LOCAL_TEXT[r.label].text}</strong>
          </li>
        ))}
      </ul>

      <h2>Server result (official)</h2>
      <ul className="card-list">
        {results.map((r, i) => (
          <li key={`${r.serverReceivedAt}-${i}`} className={`card outcome-${r.outcome.toLowerCase()}`}>
            <strong>{r.outcome}</strong> - {r.detail}
          </li>
        ))}
      </ul>
    </section>
  );
}
