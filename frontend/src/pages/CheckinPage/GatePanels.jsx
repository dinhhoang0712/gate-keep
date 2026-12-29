import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Icon, Input, Textarea } from '../../components/ui';
import { ResultPanel } from '../../components/ui/extra';
import { openQueue } from '../../offline/queue.js';
import { UNRESOLVED_MESSAGE } from '../../services/checkinService';
import { HISTORY_LABEL, PHASE_LABEL, clockWarning, fmtDateTime, fmtTime, localReasonText, outcomeView, shortId } from './gateModel';

export const GATE_CARD = 'rounded-2xl border border-gate-line bg-gate-raised p-4';
const SUB = 'text-sm text-gate-muted';

function Facts({ rows }) {
  const list = rows.filter(([, v]) => v);
  if (!list.length) return null;
  return <dl className={`${GATE_CARD} mt-3 grid gap-2 text-sm`}>{list.map(([k, v]) => <div key={k} className="grid grid-cols-[7.5rem_1fr] gap-2"><dt className="text-gate-muted">{k}</dt><dd className="min-w-0 break-words font-semibold text-gate-text">{v}</dd></div>)}</dl>;
}

/** Authoritative result (server). `result` null = ready for the next scan (empty live region stays mounted). */
export function OfficialResult({ result, busy }) {
  const v = result ? outcomeView(result.outcome) : null;
  return <div data-testid="scan-feedback" data-outcome={result?.outcome || 'IDLE'} data-authoritative={result ? 'true' : undefined}>
    {busy && <p role="status" className="mb-3 flex items-center gap-2 rounded-xl border border-gate-line bg-gate-raised px-4 py-3 font-bold text-gate-text"><Icon name="refresh" size={20} className="animate-spin motion-reduce:animate-none" />Đang kiểm tra…</p>}
    {!result ? <div className={`${GATE_CARD} grid min-h-48 place-items-center border-dashed text-center`}>
        <div><Icon name="scan" size={40} className="mx-auto text-accent-400" /><p className="mt-2 text-2xl font-extrabold text-gate-text">Sẵn sàng quét</p><p className={SUB}>Đưa mã QR vào khung hoặc nhập mã vé.</p></div>
        <ResultPanel result={null} /></div>
      : <>
        <ResultPanel result={v.kind} authoritative reason={v.reason} action={v.action} entryNo={result.outcome === 'ACCEPTED' ? result.entryNo : undefined}
          ticketType={result.ticketTypeName} code={shortId(result.ticketId)} previousAt={result.firstCheckinAt ? `Lần đầu: ${fmtDateTime(result.firstCheckinAt)}` : undefined} />
        <p className="mt-2 text-center text-sm font-semibold text-gate-muted">Máy chủ đã xác nhận · {fmtTime(result.serverReceivedAt || result.clientCheckinAt)}{' · '}<span className="font-mono text-xs">{result.outcome}</span></p>
        <Facts rows={[['Sự kiện', result.eventName], ['Người giữ vé', result.holderName]]} />
      </>}
  </div>;
}

/** Device decision while offline. Never admission-final: always PROVISIONAL shape, no entry number, no check icon. */
export function ProvisionalResult({ result }) {
  const code = result.reason;
  const base = { 'data-testid': 'scan-provisional', 'data-outcome': result.decision, 'data-authoritative': 'false' };
  if (result.decision !== 'PROVISIONAL_ADMIT' && result.decision !== 'PROVISIONAL_DENY') {
    return <div {...base} role="status"><div className="grid gap-2 rounded-2xl border-[3px] border-dashed border-accent-400 bg-gate-raised p-5 text-gate-text">
      <p className="flex items-center gap-2 text-sm font-bold uppercase tracking-wider text-accent-200"><Icon name="alert" size={18} />Tạm thời · trên thiết bị</p>
      <h2 className="text-2xl font-extrabold">{result.stored === false && code === 'QUEUE_FAILED' ? 'Không lưu được lượt quét này' : 'Chưa quyết định được'}</h2>
      <p>Không cho vào. Hãy quét lại khi có mạng hoặc báo ban tổ chức.</p>
      <p className={SUB}>{localReasonText(code)} <span className="font-mono text-xs">({code})</span></p></div></div>;
  }
  return <div {...base}>
    <ResultPanel result={result.decision} authoritative={false} reason={`${localReasonText(code)}`} />
    <Facts rows={[['Căn cứ', <span key="c" className="font-mono text-xs">{code}</span>], ['Hàng đợi', result.stored ? `Đã lưu bền · số thứ tự #${result.seq}` : ''], ['Xác minh', 'Chưa có xác nhận của máy chủ']]} />
  </div>;
}

export function UnresolvedResult({ busy, online, canOffline, onRetry, onAbandon, onUseOffline }) {
  return <div data-testid="scan-unresolved" data-outcome="UNRESOLVED" role="alert" className="grid gap-3 rounded-2xl border-[3px] border-accent-400 bg-gate-raised p-5 text-gate-text">
    <p className="flex items-center gap-2 text-sm font-bold uppercase tracking-wider text-accent-200"><Icon name="alert" size={18} />Chưa biết kết quả</p>
    <h2 className="text-2xl font-extrabold">Đừng cho vào</h2>
    <p>{UNRESOLVED_MESSAGE}</p>
    <div className="grid gap-2">
      <Button size="xl" variant="accent" icon="refresh" onClick={onRetry} disabled={busy || !online} loading={busy} loadingLabel="Đang thử lại…">Thử lại cùng lượt quét</Button>
      {canOffline && <Button size="xl" variant="secondary" data-testid="use-offline" onClick={onUseOffline} disabled={busy}>Dùng quyết định tạm thời ngoại tuyến</Button>}
      <Button size="lg" variant="secondary" onClick={onAbandon} disabled={busy}>Bỏ qua lượt quét này</Button>
    </div>
  </div>;
}

export function ConflictResult() {
  return <div data-testid="scan-conflict" data-outcome="CONFLICT" role="alert" className="grid gap-2 rounded-2xl border-[3px] border-accent-400 bg-gate-raised p-5 text-gate-text">
    <h2 className="text-2xl font-extrabold">Yêu cầu xung đột</h2><p>Mã yêu cầu này đã được dùng cho một lượt quét khác. Không cho vào; hãy quét lại mã vé để tạo lượt mới.</p></div>;
}

/** GATE-01 - connect (light card on the dark gate so the native password field stays high-contrast). */
export function ConnectCard({ draft, setDraft, connecting, online, onSubmit, offlineQueued }) {
  const [show, setShow] = useState(false);
  return <form onSubmit={onSubmit} className="grid gap-4 rounded-2xl bg-surface p-5 text-ink-900">
    <div><h2 className="text-2xl font-bold">Kết nối thiết bị</h2><p className="mt-1 text-sm text-ink-700">Dán khóa thiết bị do ban tổ chức cấp. Khóa chỉ hiện một lần khi cấp.</p></div>
    <div className="grid gap-2"><Input label="Khóa thiết bị" type={show ? 'text' : 'password'} autoComplete="off" value={draft} onChange={(e) => setDraft(e.target.value)} placeholder="Dán khóa thiết bị" disabled={connecting} />
      <button type="button" className="min-h-11 justify-self-start rounded-md px-2 text-sm font-semibold text-brand-700 underline focus-visible:outline-3 focus-visible:outline-brand-500" aria-pressed={show} onClick={() => setShow(!show)}>{show ? 'Ẩn khóa' : 'Hiện khóa'}</button></div>
    <p className="flex items-start gap-2 text-sm text-ink-700"><Icon name="lock" size={18} className="mt-0.5" />Khóa chỉ được giữ trong bộ nhớ của tab này và mất khi tải lại trang.</p>
    {!online && <Alert tone="warning" title="Cần kết nối mạng để kết nối lần đầu.">Lượt quét đang chờ trong hàng đợi{offlineQueued ? ` (${offlineQueued})` : ''} vẫn được giữ trên thiết bị.</Alert>}
    <Button type="submit" size="xl" fullWidth loading={connecting} loadingLabel="Đang kiểm tra…" disabled={!online}>Kết nối</Button>
  </form>;
}

async function exportOfflineQueue() {
  let q;
  try {
    q = await openQueue();
    const items = await q.all();
    const blob = new Blob([JSON.stringify({ exportedAt: new Date().toISOString(), kind: 'RECOVERY_FOR_REVIEW', items }, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `gate-keep-hang-doi-${Date.now()}.json`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 2000);
  } finally { q?.close(); }
}

/** GATE-06 - own screen, own shape (solid frame, no ticket glyphs), h1 takes focus. */
export function RevokedScreen({ onChangeDevice, reason }) {
  const h1 = useRef(null);
  const [pending, setPending] = useState(null);
  useEffect(() => { h1.current?.focus(); }, []);
  useEffect(() => { let q; let off = false; (async () => { try { q = await openQueue(); const all = await q.all(); if (!off) setPending(all.filter((i) => i.state !== 'ACKED').length); } catch { if (!off) setPending(null); } finally { q?.close(); } })(); return () => { off = true; }; }, []);
  return <section data-testid="device-revoked" className="grid gap-4 rounded-3xl border-4 border-gate-deny bg-gate-raised p-6 text-gate-text">
    <Icon name="ban" size={48} className="text-[#ffd9d5]" />
    <h1 ref={h1} tabIndex={-1} className="text-3xl font-extrabold outline-none">Thiết bị đã bị thu hồi</h1>
    <p className="text-lg">Dừng quét vé trên thiết bị này. Liên hệ ban tổ chức để được cấp thiết bị mới. Đây là lỗi thiết bị, không phải lỗi của vé.</p>
    <p className={SUB}>{reason}</p>
    <p className="text-sm">Lượt quét ngoại tuyến chưa gửi{pending !== null ? ` (${pending})` : ''} vẫn được giữ trên thiết bị để xuất và rà soát. Chúng không được tính là vào cửa.</p>
    <div className="grid gap-2 sm:grid-cols-2"><Button size="xl" variant="secondary" icon="copy" onClick={exportOfflineQueue}>Xuất hàng đợi chưa gửi</Button><Button size="xl" variant="accent" onClick={onChangeDevice}>Đổi thiết bị</Button></div>
  </section>;
}

/** GATE-04 - offline readiness, queue counters, sync, termination notice, clock warning. */
export function OfflinePanel({ off, online, unsupported, pinned, setPinned, fingerprint, setFingerprint }) {
  const [ackedNotice, setAckedNotice] = useState(null);
  if (unsupported) return <section className={GATE_CARD} data-testid="offline-panel"><h2 className="text-xl font-bold">Ngoại tuyến</h2><p className={SUB}>Trình duyệt này không hỗ trợ lưu trữ bền và mật mã cần thiết. Chỉ soát vé trực tuyến.</p></section>;
  const st = off.status; const q = st?.queue;
  const clock = clockWarning(st);
  const noticeKey = st?.notice ? `${st.notice.reason}` : null;
  return <section className={`${GATE_CARD} grid gap-3`} data-testid="offline-panel" data-phase={st?.phase || 'OFF'}>
    <div><h2 className="text-xl font-bold text-gate-text">Ngoại tuyến</h2><p className={SUB}>Quyết định ngoại tuyến luôn là TẠM THỜI cho đến khi máy chủ xác nhận.</p></div>
    <p data-testid="offline-phase" className="flex flex-wrap items-center gap-2 text-gate-text"><Icon name={st?.phase === 'READY' ? 'shield' : 'clock'} size={20} className="text-accent-400" /><strong>{PHASE_LABEL[st?.phase] || PHASE_LABEL.OFF}</strong>
      {st?.reason && st.phase !== 'READY' && <span className="text-sm text-gate-muted">· {localReasonText(st.reason)} <span className="font-mono text-xs">({st.reason})</span></span>}</p>
    {st?.phase === 'READY' && st.leaseNotAfter && <p className={SUB}>Gia hạn đến {fmtTime(st.leaseNotAfter)}</p>}
    {noticeKey && ackedNotice !== noticeKey && <div role="alert" data-testid="offline-notice" className="grid gap-2 rounded-xl border-2 border-gate-deny bg-[#3b1410] p-3 text-[#ffd9d5]">
      <p className="font-bold">Quyền soát vé ngoại tuyến đã bị chấm dứt ({st.notice.reason}).</p>
      <p className="text-sm">Các lượt chưa gửi được giữ lại để rà soát và không được tính là vào cửa. Hãy đồng bộ hoặc liên hệ ban tổ chức.</p>
      <Button variant="secondary" size="md" onClick={() => setAckedNotice(noticeKey)}>Tôi đã đọc</Button></div>}
    {noticeKey && ackedNotice === noticeKey && <p data-testid="offline-notice" className="text-sm text-gate-muted">Quyền ngoại tuyến đã chấm dứt ({st.notice.reason}).</p>}
    {clock && <p role="alert" className="flex items-start gap-2 rounded-xl border-2 border-accent-400 bg-[#3a2c07] p-3 text-sm text-accent-100"><Icon name="clock" size={18} className="mt-0.5" />{clock}</p>}
    {q?.outsideSession > 0 && <p role="status" className="text-sm font-semibold text-accent-100">{q.outsideSession} lượt chưa xử lý thuộc phiên khác hoặc chưa xác định được phiên. Dữ liệu vẫn được giữ trên trình duyệt để đối soát.</p>}
    {q && <div data-testid="offline-queue"><p className="sr-only">Hàng đợi: {q.pending} chờ · {q.sending} đang gửi · {q.acked} đã xác nhận · {q.blocked} bị chặn</p>
      <ul aria-hidden="true" className="grid grid-cols-2 gap-2 text-center sm:grid-cols-4">{[['chờ', q.pending], ['đang gửi', q.sending], ['đã xác nhận', q.acked], ['bị chặn', q.blocked]].map(([l, n]) => <li key={l} className="rounded-xl border border-gate-line bg-gate-bg px-2 py-2"><b className="block text-2xl text-gate-text">{n}</b><span className="text-xs text-gate-muted">{l}</span></li>)}</ul>
      {q.total === 0 || (q.pending + q.sending + q.blocked === 0) ? <p className="mt-2 text-sm text-gate-muted">{q.total ? 'Đã đồng bộ. Không còn lượt chờ gửi.' : 'Chưa có lượt quét ngoại tuyến.'}</p> : null}
      {st.lastSyncError && <p className="mt-2 flex items-center gap-2 text-sm text-accent-100"><Icon name="alert" size={16} />Lỗi đồng bộ: {localReasonText(st.lastSyncError)} <span className="font-mono text-xs">({st.lastSyncError})</span></p>}</div>}
    {(!st || st.phase === 'OFF') && <div className="grid gap-3 rounded-xl bg-surface p-4 text-ink-900">
      <Textarea label="Khóa xác minh gói tin cậy (JWK do ban tổ chức cấp khi kích hoạt)" rows={3} className="font-mono text-xs" value={pinned} onChange={(e) => setPinned(e.target.value)} placeholder='{"kty":"RSA","kid":"…","n":"…","e":"AQAB"}' />
      <Input label="Vân tay khóa (SHA-256, đọc qua kênh khác với kênh cấp khóa)" autoComplete="off" value={fingerprint} onChange={(e) => setFingerprint(e.target.value)} placeholder="hex 64 ký tự" data-testid="pin-fingerprint" />
      <Button size="lg" disabled={!online || off.busy || !pinned.trim() || !fingerprint.trim()} loading={off.busy} loadingLabel="Đang chuẩn bị…" onClick={() => off.prepare(pinned, fingerprint)}>Chuẩn bị ngoại tuyến</Button>
      {!online && <p className="text-sm text-ink-700">Cần có mạng để chuẩn bị ngoại tuyến.</p>}</div>}
    {st && st.phase !== 'OFF' && <div className="grid gap-2 sm:grid-cols-2">
      {st.phase !== 'READY' && st.phase !== 'TERMINATED' && <Button size="lg" variant="secondary" disabled={!online || off.busy} onClick={() => off.prepare(pinned, fingerprint)}>Chuẩn bị lại</Button>}
      {(st.phase === 'TERMINATED' || (q?.blocked || 0) > 0) && <Button size="lg" variant="secondary" icon="copy" onClick={exportOfflineQueue}>Xuất hàng đợi chưa gửi</Button>}
      <Button size="lg" variant="accent" icon="refresh" disabled={!online || off.busy || !q?.pending} onClick={off.syncNow}>Đồng bộ ngay</Button></div>}
  </section>;
}

/** GATE-05 - this device's server records. */
export function HistoryPanel({ rows, loading, error, onReload, pending, online }) {
  return <section className={GATE_CARD} aria-labelledby="gate-history-h">
    <div className="mb-3 flex items-center justify-between gap-2"><h2 id="gate-history-h" className="text-xl font-bold text-gate-text">Lượt quét gần đây</h2>
      <Button size="sm" variant="secondary" icon="refresh" onClick={onReload} disabled={!online || loading}>Làm mới</Button></div>
    {pending > 0 && <p className="mb-3 flex items-center gap-2 rounded-lg border-2 border-dashed border-accent-400 px-3 py-2 text-sm font-semibold text-accent-100"><Icon name="clock" size={16} />Chưa gửi: {pending} lượt tạm thời</p>}
    <div data-testid="device-history">
      {error ? <div role="alert" className="grid gap-2 text-sm text-gate-text"><p>{online ? 'Không tải được lịch sử.' : 'Lịch sử máy chủ cần kết nối mạng.'}</p>{online && <Button size="md" variant="secondary" onClick={onReload}>Thử lại</Button>}</div>
        : loading ? <p role="status" className="text-sm text-gate-muted">Đang tải…</p>
        : !rows.length ? <p className="py-6 text-center text-gate-muted">Chưa có lượt quét.</p>
        : <ul className="divide-y divide-gate-line">{rows.map((r) => { const ok = r.outcome === 'ACCEPTED'; const dup = r.outcome === 'DUPLICATE';
          return <li key={r.id || `${r.serverReceivedAt}-${r.ticketId}`} className="flex items-center gap-3 py-3">
            <span className={`grid size-10 shrink-0 place-items-center border-2 ${ok ? 'rounded-full border-[#2e9e5a] bg-[#0f3b22] text-[#c7f2d6]' : dup ? 'rounded-lg border-[#b98ad6] bg-[#2a1238] text-[#ecd8f7]' : 'border-[#e0645a] bg-[#3b1410] text-[#ffd9d5] [clip-path:polygon(30%_0,70%_0,100%_30%,100%_70%,70%_100%,30%_100%,0_70%,0_30%)]'}`}><Icon name={ok ? 'check' : dup ? 'copy' : 'ban'} size={18} /></span>
            <span className="min-w-0 flex-1"><b className="block text-gate-text">{HISTORY_LABEL[r.outcome] || r.outcome}{ok && r.entryNo ? ` · lượt ${r.entryNo}` : ''}</b>
              <span className="block text-sm text-gate-muted">{fmtTime(r.serverReceivedAt)} · vé <span className="font-mono">{shortId(r.ticketId)}</span> · <span className="font-mono text-xs">{r.outcome}</span></span></span></li>; })}</ul>}
    </div>
  </section>;
}
