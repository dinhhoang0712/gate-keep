import { useState } from 'react';
import { Alert, Badge, Button, Drawer, EmptyState, Input, Modal, Select, Skeleton, Textarea } from '../../components/ui';
import { ConfirmDialog, CopyField, KeyValueList } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { offlineApi } from './api';
import { offlineError } from './helpers';
import { useRemote } from './hooks';
import { DESIGNATION_STATE, DESIGNATION_TONE, EVIDENCE, LOCAL_DECISION, RESOLUTION, SYNC_KIND, label } from './labels';
import { LoadError, Mono, ToneChip } from './common';

export const StateChip = ({ value }) => <ToneChip table={DESIGNATION_TONE} labels={DESIGNATION_STATE} value={value} />;
const NEXT = { GRANTED: ['ACTIVE', 'REVOKED', 'EXPIRED'], ACTIVE: ['REVOKED', 'EXPIRED'], REVOKED: ['CLOSED'], EXPIRED: ['CLOSED'], CLOSED: [] };

function CloseDialog({ open, onClose, onSubmit }) {
  const [kind, setKind] = useState('E1');
  const [ref, setRef] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const bad = !ref.trim() || ref.trim().length > 200;
  const run = async (e) => {
    e.preventDefault();
    if (bad || busy) return;
    setBusy(true); setError('');
    try { await onSubmit({ evidenceKind: kind, evidenceRef: ref.trim() }); setRef(''); } catch (err) { setError(offlineError(err)); } finally { setBusy(false); }
  };
  return (
    <Modal open={open} onClose={() => !busy && onClose()} dismissible={!busy} title="Đóng designation" description="Đóng là bước cuối: thiết bị không còn authority offline. Việc đóng không chứng minh vé chưa được dùng."
      footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Hủy</Button><Button variant="danger" type="submit" form="close-form" loading={busy} loadingLabel="Đang đóng" disabled={bad}>Đóng designation</Button></>}>
      <form id="close-form" onSubmit={run} className="grid gap-4">
        <Select label="Loại bằng chứng" required value={kind} onChange={(e) => setKind(e.target.value)} options={Object.entries(EVIDENCE).map(([value, l]) => ({ value, label: l }))}
          help={kind === 'E1' ? 'E1 chỉ dùng khi lần đồng bộ đóng đã được xác nhận đủ và thiết bị chưa bị thu hồi.' : 'E2: bạn chấm dứt authority khi chưa có đồng bộ đầy đủ; ghi rõ căn cứ.'} />
        <Input label="Mã tham chiếu bằng chứng" required maxLength={200} value={ref} onChange={(e) => setRef(e.target.value)} help={`${ref.trim().length}/200 ký tự`} />
        {error && <Alert tone="danger" title="Chưa đóng được">{error}</Alert>}
      </form>
    </Modal>
  );
}

function RecoveryDialog({ open, onClose, designationId, onDone }) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [result, setResult] = useState(null);
  const parse = () => {
    let v;
    try { v = JSON.parse(text); } catch { return { error: 'Nội dung không phải JSON hợp lệ.' }; }
    const items = Array.isArray(v) ? v : v?.items;
    if (!Array.isArray(items) || items.length < 1 || items.length > 500) return { error: 'Cần một mảng 1-500 phần tử (hoặc đối tượng có khóa "items").' };
    const bad = items.findIndex((i) => !i || typeof i.idempotencyKey !== 'string' || !Number.isInteger(i.seq) || i.seq < 1 || !i.kind || !i.localDecision || typeof i.qrPayload !== 'string' || !i.clientCheckinAt);
    return bad >= 0 ? { error: `Phần tử #${bad + 1} thiếu trường bắt buộc (idempotencyKey, seq, kind, localDecision, qrPayload, clientCheckinAt).` } : { items };
  };
  const parsed = text.trim() ? parse() : null;
  const finish = () => { setResult(null); setText(''); setError(''); onClose(); };
  const submit = async (e) => {
    e.preventDefault();
    if (!parsed?.items || busy) return;
    setBusy(true); setError('');
    try { setResult(await offlineApi.recoveryImport(designationId, parsed.items)); onDone(); } catch (err) { setError(offlineError(err)); } finally { setBusy(false); }
  };
  const counts = (result?.items || []).reduce((a, i) => ({ ...a, [i.status]: (a[i.status] || 0) + 1 }), {});
  return (
    <Modal open={open} onClose={() => !busy && finish()} dismissible={!busy} size="lg" title="Nhập hàng đợi khôi phục" description="Dành cho thiết bị đã bị thu hồi. Dữ liệu chỉ được lưu để rà soát, không bao giờ là xác nhận cho vào."
      footer={result ? <Button onClick={finish}>Xong</Button>
        : <><Button variant="secondary" onClick={finish} disabled={busy}>Hủy</Button><Button type="submit" form="recovery-form" loading={busy} loadingLabel="Đang nhập" disabled={!parsed?.items}>Nhập để rà soát</Button></>}>
      {result ? (
        <div className="grid gap-3"><Alert tone="success" title="Đã lưu để rà soát">Các mục được đánh dấu cần rà soát và không được tính là đã vào.</Alert>
          <p className="text-sm text-ink-800">{Object.entries(counts).map(([k, n]) => `${k}: ${n}`).join(' · ') || 'Không có mục nào.'}</p></div>
      ) : (
        <form id="recovery-form" onSubmit={submit} className="grid gap-3">
          <Textarea label="Dữ liệu hàng đợi (JSON)" rows={8} value={text} onChange={(e) => setText(e.target.value)} spellCheck={false} className="font-mono text-sm"
            error={parsed?.error} help="Dán mảng các mục đồng bộ xuất từ thiết bị (tối đa 500)." />
          {parsed?.items && <p role="status" className="text-sm font-medium text-success-800">Hợp lệ: {parsed.items.length} mục.</p>}
          {error && <Alert tone="danger" title="Chưa nhập được">{error}</Alert>}
        </form>
      )}
    </Modal>
  );
}

function Review({ designationId, version }) {
  const { data, loading, error, reload } = useRemote((signal) => offlineApi.review(designationId, signal), [designationId, version]);
  if (loading && !data) return <Skeleton lines={3} />;
  if (error) return <LoadError error={error} onRetry={reload} title="Không tải được danh sách rà soát" />;
  const rows = data || [];
  return (
    <div className="grid gap-2">
      <p className="text-sm text-ink-700">Các quan sát cần người quyết định. Mọi quyết định tại thiết bị đều là <strong>tạm thời</strong>.</p>
      {!rows.length ? <EmptyState icon="check" title="Không có mục cần rà soát" /> : (
        <ul className="grid gap-2">{rows.map((r) => (
          <li key={r.idempotencyKey} className="grid gap-1.5 rounded-lg border border-ink-200 p-3 text-sm">
            <p className="flex flex-wrap items-center justify-between gap-2"><span className="font-semibold text-ink-900">#{r.seq} · {label(SYNC_KIND, r.kind)}</span><Badge tone="warning" icon="clock">{label(LOCAL_DECISION, r.localDecision)}</Badge></p>
            <p className="text-ink-700">Quét lúc {formatDateTime(r.clientCheckinAt)}</p>
            <p className="text-ink-700">Kết quả máy chủ: {r.outcome || '–'} · Đối chiếu: {r.reconciliationStatus || '–'}</p>
          </li>))}</ul>
      )}
    </div>
  );
}

/** Lifecycle drawer: every transition goes through an explicit confirmation that states its consequences. */
export function DesignationDrawer({ designation, eventName, deviceName, onClose, onChanged }) {
  const [d, setD] = useState(designation);
  const [dialog, setDialog] = useState(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState(null);
  const [activatedKeys, setActivatedKeys] = useState([]);
  const [version, setVersion] = useState(0);
  const next = NEXT[d.state] || [];
  const ask = (name) => { setError(''); setDialog(name); };
  const after = (message) => { setDialog(null); setNotice(message); setVersion((v) => v + 1); onChanged(); };
  const transition = async (fn, message) => {
    setError('');
    try { const r = await fn(); if (r?.designationId) setD(r); after(message(r)); } catch (e) { setError(offlineError(e)); }
  };
  const activate = async () => {
    setError('');
    try {
      const r = await offlineApi.activate(d.designationId);
      setD({ ...d, state: 'ACTIVE', activatedAt: new Date().toISOString() });
      const pinnedKeys = Array.isArray(r.pinnedBundleKeys) ? r.pinnedBundleKeys : [];
      setActivatedKeys(pinnedKeys);
      const keys = pinnedKeys.length;
      after(['success', `Đã kích hoạt. Danh sách từ chối phiên bản ${r.snapshot?.version}: ${r.snapshot?.deniedCount} vé bị từ chối. ${keys ? `${keys} khóa cần ghim vào thiết bị (hiển thị bên dưới hoặc tại mục Khóa xác minh).` : 'Chưa cấu hình khóa ghim gói offline.'}`]);
    } catch (e) { setError(offlineError(e)); }
  };
  const who = `${deviceName} · ${eventName}`;
  return (
    <Drawer open onClose={onClose} title="Designation offline" description={eventName} footer={<Button variant="secondary" onClick={onClose}>Đóng</Button>}>
      <div className="grid gap-5">
        {notice && <Alert tone={notice[0]}>{notice[1]}</Alert>}
        {activatedKeys.length > 0 && (
          <div className="grid gap-2 rounded-lg border border-ink-200 bg-surface-muted p-3">
            <p className="text-sm font-bold text-ink-900">Khóa cần ghim vào thiết bị</p>
            {activatedKeys.map((k) => (
              <div key={k.kid} className="grid gap-2">
                {k.jwk && <CopyField label={`Khóa công khai JWK (${k.kid})`} value={JSON.stringify(k.jwk)} />}
                <CopyField label={`Vân tay SHA-256 (${k.kid})`} value={k.fingerprint} />
              </div>
            ))}
          </div>
        )}
        <p className="flex flex-wrap items-center gap-2"><StateChip value={d.state} /><Badge tone="neutral" icon="info">Epoch {d.epoch}</Badge>{d.resolution && <Badge tone="info" icon="check">{label(RESOLUTION, d.resolution)}</Badge>}</p>
        <KeyValueList columns={2} items={[
          { label: 'Thiết bị', value: deviceName }, { label: 'Sự kiện', value: eventName },
          { label: 'Chỉ định lúc', value: formatDateTime(d.grantedAt) }, { label: 'Kích hoạt lúc', value: formatDateTime(d.activatedAt) },
          { label: 'Đổi trạng thái lúc', value: formatDateTime(d.stateChangedAt) }, { label: 'Mã designation', value: <Mono>{d.designationId}</Mono> },
        ]} />
        <div className="flex flex-wrap gap-2 border-t border-ink-200 pt-4">
          {d.state === 'GRANTED' && <Button icon="check" onClick={() => ask('activate')}>Kích hoạt…</Button>}
          {d.state === 'ACTIVE' && <Button variant="secondary" icon="refresh" onClick={() => ask('snapshot')}>Làm mới danh sách từ chối…</Button>}
          {next.includes('REVOKED') && <Button variant="danger" icon="ban" onClick={() => ask('revoke')}>Thu hồi…</Button>}
          {next.includes('EXPIRED') && <Button variant="secondary" icon="clock" onClick={() => ask('expire')}>Cho hết hạn…</Button>}
          {next.includes('CLOSED') && <Button variant="danger" icon="lock" onClick={() => ask('close')}>Đóng…</Button>}
          {d.state === 'REVOKED' && <Button variant="secondary" icon="plus" onClick={() => ask('recovery')}>Nhập hàng đợi khôi phục…</Button>}
          {d.state === 'CLOSED' && <p className="text-sm text-ink-600">Designation đã đóng; chỉ còn xem danh sách rà soát.</p>}
        </div>
        <section aria-labelledby="od-review"><h3 id="od-review" className="mb-2 text-sm font-bold text-ink-900">Quan sát cần rà soát</h3><Review designationId={d.designationId} version={version} /></section>
      </div>
      <ConfirmDialog open={dialog === 'activate'} onClose={() => setDialog(null)} tone="primary" title="Kích hoạt authority offline?" confirmLabel="Kích hoạt" error={error} description={who}
        consequences={['Tạo danh sách vé bị từ chối và cấp quyền quét offline cho thiết bị.', 'Mọi quyết định offline luôn là tạm thời cho đến khi đồng bộ.', 'Lease chỉ gia hạn khi sự kiện đang mở bán.']} onConfirm={activate} />
      <ConfirmDialog open={dialog === 'snapshot'} onClose={() => setDialog(null)} tone="primary" title="Làm mới danh sách từ chối?" confirmLabel="Làm mới" error={error} description={who}
        consequences={['Cắt lại danh sách vé bị từ chối; phiên bản tăng lên.', 'Thiết bị lấy bản mới ở lần đồng bộ tiếp theo.']}
        onConfirm={() => transition(() => offlineApi.snapshot(d.designationId), (r) => ['success', `Đã tạo phiên bản ${r.version}: ${r.deniedCount} vé bị từ chối.`])} />
      <ConfirmDialog open={dialog === 'revoke'} onClose={() => setDialog(null)} title="Thu hồi authority offline?" confirmLabel="Thu hồi" error={error} description={who}
        consequences={['Thiết bị ngừng được quét offline.', 'Quan sát chưa đồng bộ vẫn phải được rà soát; thu hồi không chứng minh vé chưa dùng.', 'Không thể kích hoạt lại; cần chỉ định mới.']}
        onConfirm={() => transition(() => offlineApi.revoke(d.designationId), () => ['success', 'Đã thu hồi authority.'])} />
      <ConfirmDialog open={dialog === 'expire'} onClose={() => setDialog(null)} title="Cho authority hết hạn?" confirmLabel="Cho hết hạn" error={error} description={who}
        consequences={['Thiết bị không còn được gia hạn lease.', 'Quan sát chưa đồng bộ vẫn phải được rà soát.', 'Không thể kích hoạt lại.']}
        onConfirm={() => transition(() => offlineApi.expire(d.designationId), () => ['success', 'Đã cho authority hết hạn.'])} />
      <CloseDialog open={dialog === 'close'} onClose={() => setDialog(null)}
        onSubmit={async (body) => { const r = await offlineApi.close(d.designationId, body); setD(r); after(['success', `Đã đóng: ${label(RESOLUTION, r.resolution)}.`]); }} />
      <RecoveryDialog open={dialog === 'recovery'} onClose={() => setDialog(null)} designationId={d.designationId} onDone={() => setVersion((v) => v + 1)} />
    </Drawer>
  );
}
