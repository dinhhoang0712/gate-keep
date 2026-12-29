import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import { Alert, Button, Card, CardHeader, EmptyState, Icon, Modal, Select } from '../../components/ui';
import { Checkbox } from '../../components/ui';
import { ConfirmDialog, CopyField, SegmentedControl } from '../../components/ui/extra';
import { auditService } from '../../services/auditService';
import { useAuditFilters, useRemote } from './hooks';
import { auditError, C, describeFilters, exportParams, fmtNum, fullTime, hm, relTime, resolveRange, sentence, shortId, sourceLabel } from './model';
import { PageError, RowsSkeleton, Sentence } from './parts';
import { useReplayFlow } from './ReplayFlow';

const FORMATS = [{ value: 'csv', label: 'CSV' }, { value: 'ndjson', label: 'NDJSON' }];
const RANGE_OPTIONS = [{ value: 'today', label: 'Hôm nay' }, { value: '24h', label: '24 giờ' }, { value: '7d', label: '7 ngày' }, { value: '30d', label: '30 ngày' }];
const STEPS = ['Kiểm tra bộ lọc và giới hạn 10.000 dòng', 'Ghi nhận việc xuất vào nhật ký', 'Tạo tệp', 'Tải về'];

function saveBlob(blob, name) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 5000);
}

function ExportSection() {
  const { q, set } = useAuditFilters();
  const [format, setFormat] = useState('csv');
  const [phase, setPhase] = useState(null); // confirm | running | done | error
  const [result, setResult] = useState(null);
  const [error, setError] = useState(null);
  const range = q.range && q.range !== 'all' ? q.range : '24h';
  const query = { ...q, range };
  const built = exportParams(query, format);
  const { from, to } = resolveRange(query);
  const summary = describeFilters(query);

  const run = async () => {
    setPhase('running'); setError(null);
    try {
      const r = await auditService.exportFile(built.params);
      saveBlob(r.blob, r.fileName);
      setResult(r); setPhase('done');
    } catch (e) { setError(auditError(e)); setPhase('error'); }
  };
  const close = () => setPhase(null);
  const logLink = `/admin/audit/events?${new URLSearchParams(Object.entries(query).filter(([, v]) => v))}`;

  return (
    <Card>
      <CardHeader title="Xuất nhật ký" description="Tạo tệp CSV hoặc NDJSON cho kiểm toán. Mỗi lần xuất được ghi lại trong nhật ký." />
      <div className="grid gap-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <div>
            <Select label="Khoảng thời gian" value={RANGE_OPTIONS.some((o) => o.value === range) ? range : ''} onChange={(e) => set({ range: e.target.value, from: '', to: '' })} options={RANGE_OPTIONS} placeholder={RANGE_OPTIONS.some((o) => o.value === range) ? undefined : 'Tùy chọn (từ Nhật ký)'} />
          </div>
          <Select label="Kết quả" value={q.outcome || ''} onChange={(e) => set({ outcome: e.target.value })} placeholder="Mọi kết quả" options={Object.entries(C.outcomes).map(([value, o]) => ({ value, label: o.label }))} />
          <Select label="Miền" value={q.domain || ''} onChange={(e) => set({ domain: e.target.value })} placeholder="Mọi miền" options={Object.entries(C.domains).map(([value, d]) => ({ value, label: d.label }))} />
        </div>
        <div className="rounded-lg border border-ink-200 bg-ink-50 p-3 text-sm text-ink-800" data-testid="export-scope">
          <p className="font-semibold">Sẽ xuất: {from ? `${fullTime(from)} → ${fullTime(to)}` : 'theo bộ lọc'}</p>
          <p className="text-ink-700">{summary.length ? summary.join(' · ') : 'Tất cả bản ghi trong khoảng này.'} <Link to={logLink} className="font-semibold text-brand-700 underline-offset-2 hover:underline">Chỉnh bộ lọc chi tiết trong Nhật ký</Link></p>
        </div>
        <div className="grid gap-1"><SegmentedControl label="Định dạng tệp" options={FORMATS} value={format} onChange={setFormat} /><p className="text-xs text-ink-600">CSV mở được bằng Excel; NDJSON là mỗi dòng một JSON.</p></div>
        <p className="text-sm text-ink-700">Tệp gồm: mã, giờ, dịch vụ, miền, việc, kết quả, lý do, người thực hiện, đối tượng, mã truy vết. <strong>Không gồm</strong> nội dung trước/sau hay metadata.</p>
        {built.error && <Alert tone="warning" title="Chưa xuất được với bộ lọc này">{built.error}</Alert>}
        <div><Button icon="copy" disabled={Boolean(built.error)} onClick={() => setPhase('confirm')}>Xuất tệp…</Button></div>
      </div>

      <ConfirmDialog open={phase === 'confirm'} onClose={close} onConfirm={run} tone="primary" confirmLabel={`Xuất ${format.toUpperCase()}`} cancelLabel="Hủy" title="Xuất nhật ký?"
        description={from ? `${fullTime(from)} → ${fullTime(to)}` : undefined}
        consequences={[
          'Tệp gồm thông tin nhận dạng và tóm tắt từng bản ghi; không gồm nội dung trước/sau hay metadata.',
          'Việc xuất được ghi lại (AUDIT_EXPORT_CREATED) trước khi tạo tệp. Nếu không ghi được thì không có tệp.',
          'Mỗi lần chỉ chạy một lệnh xuất của bạn.',
          'Quá 10.000 dòng thì bị từ chối chứ không cắt bớt; khi đó hãy thu hẹp khoảng thời gian.',
        ]} />
      <Modal open={phase === 'running' || phase === 'done' || phase === 'error'} onClose={close} dismissible={phase !== 'running'} size="md"
        title={phase === 'running' ? 'Đang xuất…' : phase === 'done' ? 'Đã xuất xong' : 'Chưa xuất được'}
        footer={phase === 'running' ? null : <Button onClick={close}>Xong</Button>}>
        {phase === 'running' && (
          <div role="status" className="grid gap-4">
            <ol className="grid gap-2 text-sm text-ink-800">{STEPS.map((s, i) => <li key={s} className="flex items-center gap-2"><Icon name={i === 0 ? 'check' : 'refresh'} size={16} className={i === 0 ? 'text-success-600' : 'animate-spin text-brand-600 motion-reduce:animate-none'} />{s}</li>)}</ol>
            <div className="h-2 overflow-hidden rounded-full bg-ink-100"><div className="h-full w-1/3 animate-pulse rounded-full bg-brand-600 motion-reduce:animate-none" /></div>
            <p className="text-xs text-ink-600">Máy chủ tạo tệp trong một lượt nên không có phần trăm.</p>
          </div>
        )}
        {phase === 'done' && result && (
          <div className="grid gap-3" role="status">
            <Alert tone="success" title={result.count == null ? 'Tệp đã được xuất' : `${fmtNum(result.count)} dòng đã được xuất`}>Tệp đã được tải về máy của bạn.</Alert>
            <CopyField label="Tên tệp" value={result.fileName} mono />
            <CopyField label="Mã SHA-256 của tệp (để đối chiếu)" value={result.sha256} help="Người nhận có thể tính lại SHA-256 để chắc tệp không bị sửa." />
            <div><Button variant="secondary" icon="copy" onClick={() => saveBlob(result.blob, result.fileName)}>Tải lại tệp</Button></div>
          </div>
        )}
        {phase === 'error' && error && (
          <Alert tone="danger" title={error.message}>
            {error.code === 'EXPORT_TOO_LARGE' && 'Hãy chọn khoảng thời gian ngắn hơn hoặc thêm bộ lọc (kết quả, miền) rồi xuất lại.'}
            {error.code === 'EXPORT_ALREADY_RUNNING' && 'Bạn đang có một lần xuất khác. Đợi xong rồi thử lại.'}
            {error.code && <span className="mt-1 block font-mono text-xs">Mã lỗi: {error.code}</span>}
          </Alert>
        )}
      </Modal>
    </Card>
  );
}

function ExportHistory() {
  const { from, to } = resolveRange({ range: '30d' });
  const { data, loading, error, reload } = useRemote((signal) => auditService.events({ from, to, action: 'AUDIT_EXPORT_CREATED', limit: 10 }, signal), []);
  return (
    <Card>
      <CardHeader title="Lịch sử xuất gần đây" description="Lấy từ các bản ghi AUDIT_EXPORT_CREATED trong 30 ngày." />
      {error ? <PageError error={error} onRetry={reload} /> : loading ? <RowsSkeleton rows={2} /> : !data?.items?.length ? <p className="text-sm text-ink-700">Chưa có lần xuất nào trong 30 ngày qua.</p> : (
        <ul className="divide-y divide-ink-100">
          {data.items.map((e) => <li key={e.eventId} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm"><span><Sentence parts={sentence(e)} /></span><span className="text-xs text-ink-600">{hm(e.occurredAt)} · {relTime(e.occurredAt)}</span></li>)}
        </ul>
      )}
    </Card>
  );
}

function ReplaySection() {
  const [selected, setSelected] = useState({});
  const fetchList = useCallback((signal) => auditService.reconItems({ open: true, kind: 'MISSING_IN_CENTRAL', limit: 100 }, signal), []);
  const { data, loading, error, reload } = useRemote(fetchList, []);
  const refresh = useCallback(() => { setSelected({}); reload(); }, [reload]);
  const replay = useReplayFlow({ onDone: refresh });
  const items = (data?.items || []).filter((i) => i.eventId);
  const ids = Object.keys(selected);
  const all = items.length > 0 && ids.length === items.length;
  return (
    <Card>
      <CardHeader title="Phát lại bản ghi bị mất" description="Chỉ dành cho mục “Mất ở trung tâm”: nguồn đã gửi nhưng trung tâm không có. Phát lại chỉ sao chép bản ghi audit, không lặp lại giao dịch." />
      {error ? <PageError error={error} onRetry={reload} /> : loading ? <RowsSkeleton rows={2} /> : !items.length ? (
        <EmptyState icon="check" title="Không có mục nào cần phát lại" description="Không có bản ghi nào bị mất ở trung tâm tại lần đối soát gần nhất." />
      ) : (
        <div className="grid gap-3">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <Checkbox label={`Chọn tất cả ${items.length} mục`} checked={all} onChange={(e) => setSelected(e.target.checked ? Object.fromEntries(items.map((i) => [i.eventId, true])) : {})} />
            <Button icon="refresh" disabled={!ids.length} onClick={() => replay.start(ids)}>Phát lại {ids.length ? `${ids.length} bản ghi` : ''}</Button>
          </div>
          <ul className="divide-y divide-ink-100 rounded-lg border border-ink-200">
            {items.map((i) => (
              <li key={i.itemId} className="flex items-start gap-3 px-3 py-2">
                <Checkbox label="" aria-label={`Chọn mục ${i.itemId}`} checked={Boolean(selected[i.eventId])} onChange={(e) => setSelected((s) => { const n = { ...s }; if (e.target.checked) n[i.eventId] = true; else delete n[i.eventId]; return n; })} />
                <div className="min-w-0 flex-1 text-sm"><p className="font-semibold text-ink-900">Bản ghi {shortId(i.eventId)} của {sourceLabel(i.sourceService)}</p><p className="text-xs text-ink-600">Phát hiện {relTime(i.openedAt)}{i.detail && <> · <code className="font-mono">{i.detail}</code></>}</p></div>
              </li>
            ))}
          </ul>
          {data?.nextCursor && <p className="text-xs text-ink-600">Còn nhiều mục hơn 100 mục đang hiển thị; phát lại xong sẽ thấy phần còn lại.</p>}
        </div>
      )}
      {replay.dialogs}
    </Card>
  );
}

export default function ExportTab() {
  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] lg:items-start">
      <div className="grid gap-6"><ExportSection /><ReplaySection /></div>
      <ExportHistory />
    </div>
  );
}
