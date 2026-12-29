import { useCallback, useEffect, useRef, useState } from 'react';
import { Button, Icon, Textarea } from '../../components/ui';
import { useAudioCue, useHaptics, useOnlineStatus, useStatusAnnouncer } from '../../hooks';
import { OfflineBanner } from '../../components/ui/extra';
import { MAX_QR_LENGTH, fetchRecent, fetchSession, newScanAttempt, purgeLegacyStoredKey, submitAttempt } from '../../services/checkinService';
import CameraScanner from './CameraScanner';
import { useOfflineScanner, UNSUPPORTED as OFFLINE_UNSUPPORTED } from './useOfflineScanner';
import { ConflictResult, ConnectCard, GATE_CARD, HistoryPanel, OfficialResult, OfflinePanel, ProvisionalResult, RevokedScreen, UnresolvedResult } from './GatePanels';
import { DEVICE_FAULTS } from './gateModel';

// Status pills on the dark gate surface (same tinted pairs as GateShell, contrast-tested in tests/design.test.mjs).
const TONE = {
  ok: 'border-[#2e9e5a] bg-[#0f3b22] text-[#c7f2d6]',
  warn: 'border-accent-400 bg-[#3a2c07] text-accent-100',
  bad: 'border-[#e0645a] bg-[#3b1410] text-[#ffd9d5]',
  idle: 'border-[#4f6674] bg-[#1c2a33] text-[#dbe6eb]',
};
const SOURCES = [['camera', 'Camera / Ảnh'], ['wedge', 'Máy quét'], ['manual', 'Nhập tay']];
const VIEWS = [['scan', 'Quét', 'scan'], ['history', 'Lịch sử', 'clock'], ['offline', 'Ngoại tuyến', 'wifiOff']];

function Pill({ tone = 'idle', icon, className = '', testId, children }) {
  return <li data-testid={testId} className={`inline-flex min-h-8 items-center gap-1.5 rounded-full border-[1.5px] px-3 text-[0.8125rem] font-bold ${TONE[tone]} ${className}`}><Icon name={icon} size={16} />{children}</li>;
}

export default function Checkin() {
  useEffect(() => {
    purgeLegacyStoredKey(); // the credential is memory-only now; drop the value an earlier version stored
    const manifest = document.createElement('link');
    manifest.rel = 'manifest'; manifest.href = '/checkin.webmanifest'; document.head.appendChild(manifest);
    if (import.meta.env.PROD && 'serviceWorker' in navigator) navigator.serviceWorker.register('/checkin-sw.js').catch(() => {});
    return () => manifest.remove();
  }, []);
  const [key, setKey] = useState(''), [draft, setDraft] = useState(''), [session, setSession] = useState(null);
  const [mode, setMode] = useState('camera'), [view, setView] = useState('scan'), [input, setInput] = useState('');
  const online = useOnlineStatus();
  const [rows, setRows] = useState([]), [histState, setHistState] = useState({ loading: false, error: false });
  const [result, setResult] = useState(null), [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false), [connecting, setConnecting] = useState(false);
  const [unresolved, setUnresolved] = useState(null), [conflict, setConflict] = useState(false), [revoked, setRevoked] = useState('');
  const [provisional, setProvisional] = useState(null), [pinned, setPinned] = useState(''), [fingerprint, setFingerprint] = useState('');
  const off = useOfflineScanner(key, online);
  const inputRef = useRef(null), processing = useRef(false), attempt = useRef(null), keyRef = useRef('');
  const haptics = useHaptics(), audio = useAudioCue(), { announce } = useStatusAnnouncer();

  function lockOut(text, wasRevoked = false) {
    keyRef.current = ''; setKey(''); setSession(null); setRows([]); attempt.current = null; setUnresolved(null); setProvisional(null); setMessage(wasRevoked ? '' : text);
    if (wasRevoked) setRevoked(text);
  }
  const reload = useCallback(async () => {
    if (!keyRef.current) return;
    setHistState({ loading: true, error: false });
    const recent = await fetchRecent(keyRef.current, 20);
    if (recent.kind === 'ok') { setRows(recent.rows); setHistState({ loading: false, error: false }); }
    else if (recent.kind === 'unauthorized') { setHistState({ loading: false, error: false }); lockOut('Máy chủ từ chối khóa thiết bị (đã thu hồi hoặc không còn hợp lệ).', true); }
    else setHistState({ loading: false, error: true });
  }, []);
  useEffect(() => { if (mode === 'wedge' && !busy && key && view === 'scan') inputRef.current?.focus(); }, [mode, busy, key, view]);

  // Haptic/audio cues are secondary; the visible result is always the primary signal.
  const cue = (p) => { haptics.pulse(p); audio.play(p); };

  async function connect(e) {
    e.preventDefault();
    const candidate = draft.trim();
    if (!candidate) { setMessage('Vui lòng nhập khóa thiết bị.'); return; }
    setConnecting(true); setMessage('');
    audio.prime();
    const verdict = await fetchSession(candidate);
    setConnecting(false);
    if (verdict.kind === 'ok') {
      keyRef.current = candidate; setKey(candidate); setSession(verdict.session); setDraft(''); setResult(null); setUnresolved(null); setConflict(false); setRevoked(''); setView('scan');
      setMessage('Đã kết nối thiết bị.'); announce('Đã kết nối thiết bị');
      void reload();
    } else if (verdict.kind === 'unauthorized') { setDraft(''); setMessage('Khóa thiết bị không hợp lệ hoặc đã bị thu hồi. Đây là lỗi thiết bị, không phải lỗi vé. Liên hệ ban tổ chức.'); }
    else setMessage('Không kiểm tra được khóa. Hãy kiểm tra mạng và thử lại.');
  }
  function disconnect() {
    lockOut('Đã ngắt kết nối thiết bị. Khóa thiết bị đã được xóa khỏi bộ nhớ trình duyệt.');
    setResult(null); setConflict(false); setInput(''); setDraft('');
  }

  async function run(current) {
    processing.current = true; setBusy(true); setMessage(''); setConflict(false);
    try {
      const verdict = await submitAttempt(keyRef.current, current);
      if (verdict.kind === 'result') {
        attempt.current = null; setUnresolved(null); setResult(verdict.result); setInput('');
        if (DEVICE_FAULTS.includes(verdict.result.outcome)) lockOut('Máy chủ báo thiết bị bị thu hồi hoặc không tồn tại.', true);
        else { cue({ ACCEPTED: 'admit', DUPLICATE: 'duplicate' }[verdict.result.outcome] || 'deny'); await reload(); }
      } else if (verdict.kind === 'conflict') {
        attempt.current = null; setUnresolved(null); setResult(null); setConflict(true);
      } else {
        attempt.current = current; setUnresolved({ reason: verdict.reason }); setResult(null);
      }
    } finally { processing.current = false; setBusy(false); }
  }
  // Keeps the identity of an unresolved online scan (`original`) so a retry through the offline path is never counted twice.
  // The unresolved attempt is only dropped once the observation is durably stored.
  async function recordOffline(payload, original) {
    processing.current = true;
    setBusy(true);
    setMessage('');
    try {
      const decision = await off.scan(payload, original);
      if (decision?.stored) {
        attempt.current = null;
        setUnresolved(null);
        setResult(null);
        setConflict(false);
        setProvisional(decision);
        setInput('');
        cue('provisional');
      } else if (original) {
        setMessage('Chưa lưu được lượt quét ngoại tuyến. Hãy thử lại cùng lượt quét.');
      } else {
        setResult(null);
        setProvisional(decision);
        cue('provisional');
      }
    } catch {
      setMessage('Chưa lưu được lượt quét ngoại tuyến. Hãy thử lại.');
    } finally {
      processing.current = false;
      setBusy(false);
    }
  }

  // Single pipeline for camera, image, scanner (HID) and manual input.
  async function scan(value) {
    const payload = String(value || '').trim();
    if (!payload || processing.current) return;
    if (!keyRef.current) { setMessage('Kết nối thiết bị trước khi soát vé.'); return; }
    if (payload.length > MAX_QR_LENGTH) { setMessage('Nội dung mã QR quá dài.'); return; }
    // The same QR while the online result is unresolved is a retry (same id), including after the browser reports a disconnect.
    const original = attempt.current?.qrPayload === payload ? attempt.current : undefined;
    // Offline-ready and the browser reports no network: a PROVISIONAL decision on the device (never an admission by itself).
    if (!online && off.ready) {
      await recordOffline(payload, original);
      return;
    }
    setProvisional(null);
    await run(original ?? newScanAttempt(payload));
  }
  // Network looks up but the call failed: the operator may knowingly fall back to the device's provisional decision for this same scan.
  const useOffline = () => {
    const original = attempt.current;
    if (original && off.ready && !processing.current) void recordOffline(original.qrPayload, original);
  };
  const retry = () => { if (attempt.current && !processing.current) void run(attempt.current); };
  const abandon = () => { attempt.current = null; setUnresolved(null); };

  const connected = Boolean(key && session);
  const st = off.status, q = st?.queue;
  const pending = (q?.pending || 0) + (q?.sending || 0);
  const locked = busy || !connected || Boolean(unresolved);
  const sync = !online ? 'idle' : off.busy ? 'syncing' : (q && q.total && !pending ? 'synced' : 'idle');
  const show = (v) => (view === v ? '' : 'hidden lg:block');
  // Phones: while the camera is the input, it fills the screen (status chips on top, result as a bottom sheet). Desktop layout is unchanged.
  const stage = connected && view === 'scan' && mode === 'camera';
  const hasSheet = Boolean(unresolved || conflict || provisional || result || busy);
  const dismissable = !unresolved && !busy && Boolean(result || provisional || conflict);
  const clearResult = () => { setResult(null); setProvisional(null); setConflict(false); };
  const phoneActions = [['manual', 'Nhập tay', 'edit', () => setMode('manual')], ['history', 'Lịch sử', 'clock', () => setView('history')], ['offline', 'Ngoại tuyến', 'wifiOff', () => setView('offline')]];

  const status = [
    <Pill key="net" tone={online ? 'ok' : 'warn'} icon={online ? 'check' : 'wifiOff'} className="ci-connection">{online ? 'Trực tuyến' : 'Mất mạng'}<span className="sr-only">{online ? ' — kết quả do máy chủ xác nhận' : ' — chưa thể xác nhận vé'}</span></Pill>,
    connected && <Pill key="dev" tone="idle" icon="device" testId="device-session" className={`max-w-full min-w-0 ${stage ? 'max-lg:hidden' : ''}`}><span className="truncate">{session.label} · {session.eventName ? session.eventName : 'Mọi sự kiện'}</span></Pill>,
    connected && !OFFLINE_UNSUPPORTED && <Pill key="off" tone={st?.phase === 'READY' ? 'ok' : st?.phase === 'TERMINATED' ? 'bad' : 'idle'} icon={st?.phase === 'READY' ? 'shield' : 'ban'}>Ngoại tuyến: {st?.phase === 'READY' ? 'sẵn sàng' : st?.phase === 'TERMINATED' ? 'đã chấm dứt' : st?.phase === 'DEGRADED' ? 'suy giảm' : 'chưa sẵn sàng'}</Pill>,
    connected && q && (q.total > 0) && <Pill key="q" tone={pending ? 'warn' : 'idle'} icon="clock">Hàng đợi: {pending}</Pill>,
  ].filter(Boolean);

  return <div className="grid gap-4 pb-24 lg:pb-4 lg:[width:min(72rem,calc(100vw-2rem))] lg:[margin-inline:calc((100%-min(72rem,calc(100vw-2rem)))/2)]">
    <h1 className="sr-only">Soát vé tại cổng</h1>
    <ul aria-label="Trạng thái thiết bị" className={`flex flex-wrap gap-2 ${stage ? 'max-lg:fixed max-lg:inset-x-4 max-lg:top-[max(0.75rem,env(safe-area-inset-top))] max-lg:z-40' : ''}`}>{status}</ul>
    <OfflineBanner online={online} pending={pending} syncState={sync} conflicts={0} className="-mx-4" />
    {message && <div role="status" className={`flex items-start justify-between gap-3 rounded-xl border border-gate-line bg-gate-raised px-4 py-3 text-gate-text ${stage ? 'max-lg:fixed max-lg:inset-x-4 max-lg:top-20 max-lg:z-40' : ''}`}><span className="min-w-0 flex-1">{message}</span>
      <button type="button" aria-label="Đóng thông báo" onClick={() => setMessage('')} className="grid size-11 shrink-0 -my-2 -mr-2 place-items-center rounded-full hover:bg-gate-bg focus-visible:outline-3 focus-visible:outline-accent-400"><Icon name="x" size={18} /></button></div>}

    {revoked ? <RevokedScreen reason={revoked} onChangeDevice={() => { setRevoked(''); setMessage(''); }} />
    : !connected ? <div className="mx-auto w-full max-w-md"><ConnectCard draft={draft} setDraft={setDraft} connecting={connecting} online={online} onSubmit={connect} /></div>
    : <>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,24rem)] lg:items-start">
       <div className="contents lg:col-start-1 lg:row-start-1 lg:flex lg:flex-col lg:gap-4">
        <div className={`order-2 grid gap-4 ${show('scan')}`}>
          <section className={`${GATE_CARD} grid gap-4 ${mode === 'camera' ? 'max-lg:contents' : ''}`} aria-label="Nhận mã vé">
            <div role="tablist" aria-label="Nguồn mã" className={`grid grid-cols-3 gap-1 rounded-xl border border-gate-line bg-gate-bg p-1 ${mode === 'camera' ? 'max-lg:hidden' : ''}`}>
              {SOURCES.map(([id, label]) => <button key={id} role="tab" type="button" aria-selected={mode === id} onClick={() => setMode(id)}
                className={`min-h-12 rounded-lg px-1 text-sm font-bold focus-visible:outline-3 focus-visible:outline-offset-1 focus-visible:outline-accent-400 ${mode === id ? 'bg-accent-400 text-ink-950' : 'text-gate-text hover:bg-gate-raised'}`}>{label}</button>)}
            </div>
            {mode === 'camera' ? <CameraScanner onScan={scan} disabled={locked} phoneActions={phoneActions} />
              : <form className="grid gap-3 rounded-xl bg-surface p-4 text-ink-900" onSubmit={(e) => { e.preventDefault(); void scan(input); }}>
                <p className="text-sm text-ink-700">{mode === 'wedge' ? 'Máy quét USB/Bluetooth: quét mã rồi nhấn Enter. Giữ con trỏ trong ô nhận mã.' : 'Dán toàn bộ chuỗi nội dung QR để máy chủ kiểm tra.'}</p>
                {mode === 'wedge'
                  ? <label className="grid gap-1.5 text-sm font-semibold" htmlFor="ci-payload">Nội dung mã QR<input id="ci-payload" ref={inputRef} autoComplete="off" value={input} onChange={(e) => setInput(e.target.value)} disabled={locked} placeholder="Sẵn sàng nhận mã từ máy quét…" className="min-h-14 w-full rounded-md border-[1.5px] border-ink-300 bg-surface px-3.5 text-base font-normal text-ink-900 placeholder:text-ink-500 focus-visible:border-brand-500 focus-visible:outline-none focus-visible:ring-4 focus-visible:ring-brand-100 disabled:bg-ink-100" /></label>
                  : <Textarea id="ci-payload" label="Nội dung mã QR" value={input} onChange={(e) => setInput(e.target.value)} rows={4} placeholder="kid.payload.signature" disabled={locked} className="font-mono text-xs" />}
                <Button type="submit" size="xl" fullWidth disabled={locked || !input.trim()} loading={busy} loadingLabel="Đang kiểm tra…">Kiểm tra vé</Button>
              </form>}
          </section>
        </div>
        <div className={`order-4 grid gap-4 ${show('offline')}`}>
          <OfflinePanel off={off} online={online} unsupported={OFFLINE_UNSUPPORTED} pinned={pinned} setPinned={setPinned} fingerprint={fingerprint} setFingerprint={setFingerprint} />
          <section className={`${GATE_CARD} grid gap-3`} aria-label="Thiết lập thiết bị">
            <h2 className="text-xl font-bold text-gate-text">Phản hồi tại cổng</h2>
            <p className="text-sm text-gate-muted">Rung và âm báo chỉ là phụ; kết quả luôn hiển thị bằng hình khung, biểu tượng và chữ.</p>
            <label className="flex min-h-11 items-center gap-3 text-gate-text"><input type="checkbox" className="size-6 accent-[var(--color-accent-400)]" checked={haptics.enabled} disabled={!haptics.supported} onChange={(e) => haptics.setEnabled(e.target.checked)} />Rung khi có kết quả{!haptics.supported && <span className="text-sm text-gate-muted"> (trình duyệt không hỗ trợ)</span>}</label>
            <label className="flex min-h-11 items-center gap-3 text-gate-text"><input type="checkbox" className="size-6 accent-[var(--color-accent-400)]" checked={audio.enabled} disabled={!audio.supported} onChange={(e) => { audio.prime(); audio.setEnabled(e.target.checked); }} />Âm báo ngắn</label>
            <Button variant="secondary" size="lg" onClick={disconnect} disabled={busy}>Ngắt kết nối thiết bị</Button>
          </section>
        </div>
       </div>
       <div className="contents lg:col-start-2 lg:row-start-1 lg:flex lg:flex-col lg:gap-4">
        {/* RESULT first on a phone: the answer stays above the fold while the camera is below */}
        <div className={`order-1 grid gap-4 ${show('scan')} ${stage ? (hasSheet ? 'max-lg:fixed max-lg:inset-x-0 max-lg:bottom-0 max-lg:z-40 max-lg:max-h-[62vh] max-lg:overflow-y-auto max-lg:rounded-t-3xl max-lg:border-t-2 max-lg:border-gate-line max-lg:bg-gate-bg max-lg:p-4 max-lg:pb-[calc(1rem+env(safe-area-inset-bottom))]' : 'max-lg:sr-only') : ''}`} data-testid="result-sheet">
          {unresolved ? <UnresolvedResult busy={busy} online={online} canOffline={off.ready} onRetry={retry} onAbandon={abandon} onUseOffline={useOffline} />
            : conflict ? <ConflictResult />
            : provisional ? <ProvisionalResult result={provisional} />
            : <OfficialResult result={result} busy={busy} />}
          {stage && dismissable && <Button size="xl" variant="accent" fullWidth className="lg:hidden" onClick={clearResult}>Quét vé tiếp theo</Button>}
        </div>
        <div className={`order-3 ${show('history')}`}>
          <HistoryPanel rows={rows} loading={histState.loading && !rows.length} error={histState.error} onReload={reload} pending={pending} online={online} />
        </div>
       </div>
      </div>
      <nav aria-label="Chế độ" className="fixed inset-x-0 bottom-0 z-20 border-t border-gate-line bg-gate-raised px-4 pb-[calc(0.75rem+env(safe-area-inset-bottom))] pt-3 lg:hidden">
        <div className="mx-auto grid max-w-3xl grid-cols-3 gap-3">{VIEWS.map(([id, label, icon]) => <button key={id} type="button" aria-current={view === id ? 'page' : undefined} onClick={() => setView(id)}
          className={`flex min-h-14 flex-col items-center justify-center gap-0.5 rounded-2xl border-[1.5px] text-sm font-bold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-accent-400 ${view === id ? 'border-accent-400 bg-accent-400 text-ink-950' : 'border-gate-line text-gate-text'}`}>
          <Icon name={icon} size={20} />{label}{id === 'offline' && pending > 0 && <span className="sr-only"> ({pending} chờ gửi)</span>}</button>)}</div>
      </nav>
    </>}
  </div>;
}
