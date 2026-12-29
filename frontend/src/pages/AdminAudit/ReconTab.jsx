import { useCallback, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Alert, Badge, Button, Card, EmptyState, Icon, Modal, Select, Table, Textarea, useToast } from '../../components/ui';
import { Checkbox, ChoiceGroup, Radio } from '../../components/ui';
import { CopyField, DataToolbar, SegmentedControl } from '../../components/ui/extra';
import { auditService } from '../../services/auditService';
import { useAudit, useRemote } from './hooks';
import { attentionOf, auditError, C, dmy, duration, fmtNum, fullTime, hm, iconName, relTime, shortId, sourceLabel } from './model';
import { PageError, RowsSkeleton } from './parts';
import { useReplayFlow } from './ReplayFlow';

const SEV_TONE = { info: 'neutral', notice: 'info', warning: 'warning', critical: 'danger' };
const SEV_WORD = { info: 'Thông tin', notice: 'Lưu ý', warning: 'Cảnh báo', critical: 'Nghiêm trọng' };
const SUBS = [{ value: 'items', label: 'Mục lệch' }, { value: 'failures', label: 'Lỗi tiếp nhận' }, { value: 'runs', label: 'Các lần chạy' }];
const SOURCES = Object.entries(C.sources).filter(([k]) => k !== 'audit-service').map(([value, label]) => ({ value, label }));

function SourceCards() {
  const { status } = useAudit();
  const sources = (status.data?.asOf?.sources || []).filter((s) => s.sourceService !== 'audit-service');
  const att = attentionOf(status.data);
  return (
    <section aria-label="Tình trạng theo dịch vụ nguồn" className="grid gap-4 lg:grid-cols-3">
      {status.loading && !status.data ? [0, 1, 2].map((i) => <Card key={i}><div className="ui-skeleton h-24 rounded-md" /></Card>) : status.error ? <div className="lg:col-span-3"><PageError error={status.error} onRetry={status.reload} /></div> : (
        <>
          {sources.map((s) => {
            const cp = s.checkpoint, open = Object.values(s.openItemsByKind || {}).reduce((a, b) => a + Number(b), 0);
            const pct = cp?.sourceEventCount ? Math.min(100, Math.round((Number(cp.centralEventCount) / Number(cp.sourceEventCount)) * 100)) : null;
            return (
              <Card key={s.sourceService}>
                <div className="flex items-center justify-between gap-2"><h3 className="font-sans text-base font-semibold text-ink-900">{sourceLabel(s.sourceService)}</h3>{!cp ? <Badge tone="neutral" icon="clock">Chưa đối soát</Badge> : open ? <Badge tone="warning" icon="alert">{open} mục lệch</Badge> : <Badge tone="success" icon="check">Khớp</Badge>}</div>
                <p className="mt-2 font-display text-2xl font-bold tabular-nums text-ink-950" style={{ fontFamily: 'var(--font-display, inherit)' }}>{cp ? `${fmtNum(cp.centralEventCount)}/${fmtNum(cp.sourceEventCount)}` : '–'}<span className="ml-2 font-sans text-sm font-normal text-ink-600">bản ghi</span></p>
                {pct !== null && <div className="mt-2 h-2 rounded-full bg-ink-100" role="img" aria-label={`Khớp ${pct}%`}><div className={`h-full rounded-full ${open ? 'bg-warning-600' : 'bg-success-600'}`} style={{ width: `${pct}%` }} /></div>}
                <p className="mt-2 text-sm text-ink-700">{cp ? `Đối soát lúc ${hm(cp.lastCompleteStartedAt)} · ${relTime(cp.lastCompleteStartedAt)}` : 'Chưa có lần đối soát hoàn tất.'}</p>
                {s.latestRun && s.latestRun.status !== 'COMPLETED' && <p className="mt-1 text-xs text-warning-800">Lần chạy gần nhất: {C.runStatus[s.latestRun.status]?.label || s.latestRun.status}</p>}
              </Card>
            );
          })}
          <Card className="bg-ink-50">
            <h3 className="font-sans text-base font-semibold text-ink-900">Cách đọc</h3>
            <p className="mt-1 text-sm text-ink-700">&ldquo;Khớp&rdquo; chỉ đúng tại lần đối soát gần nhất; không phải lời cam kết nhật ký luôn đầy đủ. {att ? `Hiện có ${att.items} mục lệch đang mở và ${att.failures} lỗi tiếp nhận chưa xử lý.` : ''}</p>
          </Card>
        </>
      )}
    </section>
  );
}

function ReviewDialog({ item, onClose, onSaved }) {
  const toast = useToast();
  const [status, setStatus] = useState('INVESTIGATING');
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const len = text.trim().length;
  const invalid = len < 10 || len > 1000;
  const submit = async (e) => {
    e.preventDefault();
    if (invalid || busy) return;
    setBusy(true); setError(null);
    try {
      await auditService.reviewItem(item.itemId, { status, justification: text.trim() });
      toast({ tone: 'success', title: 'Đã lưu ghi chú rà soát', description: 'Mục vẫn mở cho đến khi đối soát xác nhận đã khớp.' });
      onSaved();
    } catch (err) {
      const info = auditError(err);
      setError(info);
      if (info.code === 'ITEM_ALREADY_CLOSED') onSaved(true);
    } finally { setBusy(false); }
  };
  return (
    <Modal open onClose={busy ? undefined : onClose} dismissible={!busy} size="md" title="Ghi chú rà soát"
      description={`Mục #${item.itemId} · ${C.itemKinds[item.kind]?.label || item.kind}`}
      footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Hủy</Button><Button type="submit" form="audit-review-form" loading={busy} loadingLabel="Đang lưu" disabled={invalid}>Lưu ghi chú</Button></>}>
      <form id="audit-review-form" onSubmit={submit} className="grid gap-4">
        <Alert tone="info" title="Ghi chú không đóng mục">Rà soát thêm một dòng ghi chú có tên bạn. Mục, bản ghi audit và bằng chứng nguồn không bị đổi. Chỉ đối soát tự động (hoặc phát lại) mới đóng được mục.</Alert>
        <ChoiceGroup legend="Tình trạng">
          {Object.entries(C.reviewStates).map(([v, m]) => <Radio key={v} name="review-status" label={m.label} help={m.explain} checked={status === v} onChange={() => setStatus(v)} />)}
        </ChoiceGroup>
        <Textarea label="Lý do / ghi chú" help={`${len}/1000 ký tự (tối thiểu 10).`} value={text} onChange={(e) => setText(e.target.value)} maxLength={1000} rows={4}
          error={len > 0 && len < 10 ? 'Cần ít nhất 10 ký tự.' : undefined} />
        {error && <Alert tone="danger" title={error.message}>{error.code === 'ITEM_ALREADY_CLOSED' ? 'Danh sách sẽ được làm mới.' : error.code && `Mã lỗi: ${error.code}`}</Alert>}
      </form>
    </Modal>
  );
}

function Reviews({ itemId }) {
  const { data, loading, error } = useRemote((signal) => auditService.itemReviews(itemId, signal), [itemId]);
  if (loading) return <p className="text-sm text-ink-600" role="status">Đang tải lịch sử rà soát…</p>;
  if (error) return <p className="text-sm text-danger-800">{error.message}</p>;
  if (!data?.reviews?.length) return <p className="text-sm text-ink-600">Chưa ai rà soát mục này.</p>;
  return (
    <ul className="grid gap-2">
      {data.reviews.map((r) => (
        <li key={r.reviewId} className="rounded-md border border-ink-200 bg-ink-50 px-3 py-2 text-sm">
          <p className="font-semibold text-ink-900">{C.reviewStates[r.status]?.label || r.status} <span className="font-normal text-ink-600">· {fullTime(r.reviewedAt)} · người rà soát {shortId(r.reviewerUserId)}</span></p>
          <p className="mt-0.5 whitespace-pre-wrap break-words text-ink-800">{r.justification}</p>
        </li>
      ))}
    </ul>
  );
}

function ItemCard({ item, selected, onSelect, onReplay, onReview }) {
  const k = C.itemKinds[item.kind] || { label: item.kind, severity: 'notice', explain: 'Loại mục chưa có trong từ điển.', action: '', replayable: false };
  const rs = item.reviewState ? C.reviewStates[item.reviewState] : null;
  const [showReviews, setShowReviews] = useState(false);
  const open = !item.closedAt;
  return (
    <li className="min-w-0 rounded-xl border border-ink-200 bg-surface p-4 shadow-card [overflow-wrap:anywhere] sm:p-5" data-testid="recon-item">
      <div className="flex items-start gap-3">
        {open && k.replayable && <Checkbox label="" aria-label={`Chọn mục ${item.itemId} để phát lại`} checked={selected} onChange={(e) => onSelect(item, e.target.checked)} className="mt-0.5" />}
        <div className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)] gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Badge tone={SEV_TONE[k.severity]} icon={k.severity === 'info' ? 'info' : 'alert'}>{SEV_WORD[k.severity]}</Badge>
            <h3 className="font-sans text-base font-semibold text-ink-950">{k.label}</h3>
            {open ? (rs ? <Badge tone="info" icon={iconName(rs.icon)}>{rs.label}</Badge> : <Badge tone="neutral" icon="clock">Chưa ai xem</Badge>) : <Badge tone="success" icon="check">Đã đóng {dmy(item.closedAt)}</Badge>}
          </div>
          <p className="text-sm text-ink-700">{k.explain}</p>
          <p className="text-xs text-ink-600">{sourceLabel(item.sourceService)} · phát hiện {fullTime(item.openedAt)} ({relTime(item.openedAt)}) · mục #{item.itemId}{item.detail && <> · <code className="font-mono">{item.detail}</code></>}</p>
          {open && k.action && <p className="rounded-md bg-brand-50 px-3 py-2 text-sm text-brand-900"><strong>Nên làm:</strong> {k.action}</p>}
          {item.eventId && <CopyField label="Mã bản ghi audit liên quan" value={item.eventId} />}
          {showReviews && <div><Reviews itemId={item.itemId} /></div>}
          <div className="flex flex-wrap gap-2 pt-1">
            {open && k.replayable && <Button size="sm" icon="refresh" onClick={() => onReplay([item.eventId])}>Phát lại</Button>}
            {open && <Button size="sm" variant="secondary" icon="edit" onClick={() => onReview(item)}>Ghi chú rà soát</Button>}
            <Button size="sm" variant="ghost" onClick={() => setShowReviews((v) => !v)} aria-expanded={showReviews}>{showReviews ? 'Ẩn lịch sử rà soát' : 'Lịch sử rà soát'}</Button>
          </div>
        </div>
      </div>
    </li>
  );
}

/** Cursor-paged list helper: first page via useRemote, later pages appended on demand (reset whenever the first page is reloaded). */
function usePaged(fetchPage, deps) {
  const first = useRemote((signal) => fetchPage(undefined, signal), deps);
  const [extra, setExtra] = useState({ base: null, items: [], cursor: undefined, busy: false });
  const fresh = extra.base === first.data && first.data !== null;
  const mine = fresh ? extra : EMPTY_EXTRA;
  const cursor = mine.cursor === undefined ? first.data?.nextCursor : mine.cursor;
  const more = useCallback(async () => {
    const base = first.data;
    setExtra({ base, items: mine.items, cursor: mine.cursor, busy: true });
    try {
      const body = await fetchPage(cursor);
      setExtra({ base, items: [...mine.items, ...(body.items || [])], cursor: body.nextCursor || null, busy: false });
    } catch { setExtra({ base, items: mine.items, cursor: mine.cursor, busy: false }); }
  }, [cursor, fetchPage, first.data, mine.items, mine.cursor]);
  return { ...first, items: [...(first.data?.items || []), ...mine.items], hasMore: Boolean(cursor), loadingMore: mine.busy, more };
}
const EMPTY_EXTRA = { items: [], cursor: undefined, busy: false };

function ItemsView() {
  const [params, setParams] = useSearchParams();
  const open = params.get('open') || 'true', kind = params.get('kind') || '', source = params.get('source') || '';
  const setP = (patch) => setParams((p) => { const n = new URLSearchParams(p); Object.entries(patch).forEach(([k, v]) => (v ? n.set(k, v) : n.delete(k))); return n; }, { replace: true });
  const { status } = useAudit();
  const [selected, setSelected] = useState({});
  const [reviewing, setReviewing] = useState(null);
  const fetchPage = useCallback((cursor, signal) => auditService.reconItems({ open: open === 'all' ? undefined : open, kind, sourceService: source, cursor }, signal), [open, kind, source]);
  const list = usePaged(fetchPage, [open, kind, source]);
  const refresh = useCallback(() => { setSelected({}); list.reload(); status.reload(); }, [list, status]);
  const replay = useReplayFlow({ onDone: refresh });
  const ids = Object.values(selected).map((i) => i.eventId);
  return (
    <div className="grid gap-4">
      <DataToolbar total={list.loading ? undefined : `${list.items.length} mục${list.hasMore ? '+' : ''}`} selectedCount={ids.length}
        selectionActions={<Button size="sm" icon="refresh" onClick={() => replay.start(ids)}>Phát lại {ids.length} mục đã chọn</Button>}>
        <div className="flex flex-wrap items-end gap-3">
          <SegmentedControl label="Trạng thái mục" size="sm" value={open} onChange={(v) => setP({ open: v === 'true' ? '' : v })} options={[{ value: 'true', label: 'Đang mở' }, { value: 'false', label: 'Đã đóng' }, { value: 'all', label: 'Tất cả' }]} />
          <Select label="Loại" wrapperClassName="min-w-52" value={kind} onChange={(e) => setP({ kind: e.target.value })} placeholder="Mọi loại" options={Object.entries(C.itemKinds).map(([value, m]) => ({ value, label: m.label }))} />
          <Select label="Nguồn" wrapperClassName="min-w-44" value={source} onChange={(e) => setP({ source: e.target.value })} placeholder="Mọi nguồn" options={SOURCES} />
        </div>
      </DataToolbar>
      <p className="text-xs text-ink-600">Chỉ mục “Mất ở trung tâm” mới phát lại được. Ghi chú rà soát không đóng mục.</p>
      {list.error ? <PageError error={list.error} onRetry={list.reload} /> : list.loading && !list.items.length ? <RowsSkeleton rows={3} /> : !list.items.length ? (
        <EmptyState icon="check" title={open === 'true' ? 'Không có mục lệch nào, tất cả khớp' : 'Không có mục nào'} description={open === 'true' ? 'Mọi bản ghi của dịch vụ nguồn đều có ở trung tâm tại lần đối soát gần nhất.' : 'Thử đổi bộ lọc.'} />
      ) : (
        <ul className="grid gap-3">
          {list.items.map((it) => <ItemCard key={it.itemId} item={it} selected={Boolean(selected[it.itemId])} onSelect={(i, on) => setSelected((s) => { const n = { ...s }; if (on) n[i.itemId] = i; else delete n[i.itemId]; return n; })} onReplay={replay.start} onReview={setReviewing} />)}
        </ul>
      )}
      {list.hasMore && <div className="flex justify-center"><Button variant="secondary" loading={list.loadingMore} loadingLabel="Đang tải…" onClick={list.more}>Tải thêm mục</Button></div>}
      {reviewing && <ReviewDialog item={reviewing} onClose={() => setReviewing(null)} onSaved={() => { setReviewing(null); refresh(); }} />}
      {replay.dialogs}
    </div>
  );
}

function FailuresView() {
  const [params, setParams] = useSearchParams();
  const kind = params.get('kind') || '', resolved = params.get('resolved') || 'false';
  const setP = (patch) => setParams((p) => { const n = new URLSearchParams(p); Object.entries(patch).forEach(([k, v]) => (v ? n.set(k, v) : n.delete(k))); return n; }, { replace: true });
  const fetchPage = useCallback((cursor, signal) => auditService.ingestionFailures({ kind, resolved: resolved === 'all' ? undefined : resolved, cursor }, signal), [kind, resolved]);
  const list = usePaged(fetchPage, [kind, resolved]);
  return (
    <div className="grid gap-4">
      <Alert tone="info" title="Bản ghi bị từ chối khi tiếp nhận">Trung tâm không lưu nội dung các bản ghi này, chỉ lưu dấu vết để bạn biết có việc bị bỏ lỡ. Hiện chưa có thao tác đánh dấu đã xử lý trên giao diện (chưa hỗ trợ): khi nguồn được sửa và phát lại, mục sẽ tự có dấu đã xử lý.</Alert>
      <DataToolbar total={list.loading ? undefined : `${list.items.length} lỗi${list.hasMore ? '+' : ''}`}>
        <div className="flex flex-wrap items-end gap-3">
          <SegmentedControl label="Trạng thái lỗi" size="sm" value={resolved} onChange={(v) => setP({ resolved: v === 'false' ? '' : v })} options={[{ value: 'false', label: 'Chưa xử lý' }, { value: 'true', label: 'Đã xử lý' }, { value: 'all', label: 'Tất cả' }]} />
          <Select label="Loại lỗi" wrapperClassName="min-w-56" value={kind} onChange={(e) => setP({ kind: e.target.value })} placeholder="Mọi loại" options={Object.entries(C.failureKinds).map(([value, m]) => ({ value, label: m.label }))} />
        </div>
      </DataToolbar>
      {list.error ? <PageError error={list.error} onRetry={list.reload} /> : list.loading && !list.items.length ? <RowsSkeleton rows={3} /> : !list.items.length ? (
        <EmptyState icon="check" title={resolved === 'false' ? 'Không có lỗi tiếp nhận chưa xử lý' : 'Không có lỗi nào'} description="Mọi bản ghi gửi tới trung tâm đều được tiếp nhận." />
      ) : (
        <ul className="grid gap-3">
          {list.items.map((f) => {
            const k = C.failureKinds[f.kind] || { label: f.kind, severity: 'notice', explain: 'Loại lỗi chưa có trong từ điển.', action: '' };
            return (
              <li key={f.failureId} className="min-w-0 rounded-xl [overflow-wrap:anywhere] border border-ink-200 bg-surface p-4 shadow-card sm:p-5" data-testid="ingest-failure">
                <div className="flex flex-wrap items-center gap-2">
                  <Badge tone={SEV_TONE[k.severity]} icon="alert">{SEV_WORD[k.severity]}</Badge>
                  <h3 className="font-sans text-base font-semibold text-ink-950">{k.label}</h3>
                  {f.resolvedAt ? <Badge tone="success" icon="check">Đã xử lý {dmy(f.resolvedAt)}</Badge> : <Badge tone="warning" icon="clock">Chưa xử lý</Badge>}
                </div>
                <p className="mt-2 text-sm text-ink-700">{k.explain}</p>
                <p className="mt-1 text-xs text-ink-600"><strong className="tabular-nums">{f.occurrences}</strong> lần gặp · lần đầu {fullTime(f.firstSeenAt)} · gần nhất {fullTime(f.lastSeenAt)} · {sourceLabel(f.sourceService)}{f.reasonCode && <> · <code className="font-mono">{f.reasonCode}</code></>}</p>
                {!f.resolvedAt && k.action && <p className="mt-2 rounded-md bg-brand-50 px-3 py-2 text-sm text-brand-900"><strong>Nên làm:</strong> {k.action}</p>}
                {f.kind === 'INTEGRITY_CONFLICT' && f.incomingFingerprint && (
                  <div className="mt-3 grid gap-2 sm:grid-cols-2"><CopyField label="Dấu vân tay bản ghi đã lưu" value={f.storedFingerprint || '(không có)'} /><CopyField label="Dấu vân tay bản ghi mới (bị từ chối)" value={f.incomingFingerprint} /></div>
                )}
                {f.eventId && <div className="mt-3"><CopyField label="Mã bản ghi audit" value={f.eventId} /></div>}
                {f.resolvedBy && <p className="mt-2 text-xs text-ink-600">Xử lý bởi: {f.resolvedBy}</p>}
              </li>
            );
          })}
        </ul>
      )}
      {list.hasMore && <div className="flex justify-center"><Button variant="secondary" loading={list.loadingMore} loadingLabel="Đang tải…" onClick={list.more}>Tải thêm</Button></div>}
    </div>
  );
}

function RunsView() {
  const [params, setParams] = useSearchParams();
  const source = params.get('source') || '', st = params.get('status') || '';
  const setP = (patch) => setParams((p) => { const n = new URLSearchParams(p); Object.entries(patch).forEach(([k, v]) => (v ? n.set(k, v) : n.delete(k))); return n; }, { replace: true });
  const fetchPage = useCallback((cursor, signal) => auditService.reconRuns({ sourceService: source, status: st, cursor }, signal), [source, st]);
  const list = usePaged(fetchPage, [source, st]);
  const columns = [
    { key: 'startedAt', header: 'Bắt đầu', primary: true, render: (r) => <span>{fullTime(r.startedAt)}<span className="block text-xs text-ink-600">{relTime(r.startedAt)}</span></span> },
    { key: 'source', header: 'Nguồn', render: (r) => sourceLabel(r.sourceService) },
    { key: 'status', header: 'Trạng thái', render: (r) => { const m = C.runStatus[r.status] || { label: r.status, icon: 'info', tone: 'neutral' }; return <Badge tone={m.tone} icon={iconName(m.icon)}>{r.status === 'SOURCE_UNAVAILABLE' ? 'Nguồn không phản hồi' : m.label}</Badge>; } },
    { key: 'src', header: 'Bản ghi nguồn', align: 'right', render: (r) => (r.sourceCount == null ? '–' : fmtNum(r.sourceCount)) },
    { key: 'match', header: 'Khớp', align: 'right', render: (r) => (r.matchedCount == null ? '–' : fmtNum(r.matchedCount)) },
    { key: 'diff', header: 'Lệch', align: 'right', render: (r) => (r.discrepancyCount ? <strong className="text-warning-800">{fmtNum(r.discrepancyCount)}</strong> : r.discrepancyCount === 0 ? '0' : '–') },
    { key: 'dur', header: 'Thời gian chạy', align: 'right', render: (r) => (r.finishedAt ? duration((Date.parse(r.finishedAt) - Date.parse(r.startedAt)) / 1000) : '–') },
  ];
  return (
    <div className="grid gap-4">
      <DataToolbar total={list.loading ? undefined : `${list.items.length} lần chạy${list.hasMore ? '+' : ''}`}>
        <div className="flex flex-wrap items-end gap-3">
          <Select label="Nguồn" wrapperClassName="min-w-44" value={source} onChange={(e) => setP({ source: e.target.value })} placeholder="Mọi nguồn" options={SOURCES} />
          <Select label="Trạng thái" wrapperClassName="min-w-44" value={st} onChange={(e) => setP({ status: e.target.value })} placeholder="Mọi trạng thái" options={Object.entries(C.runStatus).map(([value, m]) => ({ value, label: m.label }))} />
        </div>
      </DataToolbar>
      {list.error ? <PageError error={list.error} onRetry={list.reload} /> : list.loading && !list.items.length ? <RowsSkeleton rows={4} /> : (
        <Table caption="Các lần đối soát" columns={columns} rows={list.items} getRowKey={(r) => r.runId} busy={list.loading}
          empty={<EmptyState icon="clock" title="Chưa có lần đối soát nào" description="Đối soát chạy theo lịch của hệ thống; giao diện chưa có nút chạy ngay (chưa hỗ trợ)." />} />
      )}
      {list.hasMore && <div className="flex justify-center"><Button variant="secondary" loading={list.loadingMore} loadingLabel="Đang tải…" onClick={list.more}>Tải thêm</Button></div>}
    </div>
  );
}

export default function ReconTab({ forcedView }) {
  const [params] = useSearchParams();
  const view = forcedView || (params.get('view') === 'runs' ? 'runs' : 'items');
  const current = view;
  return (
    <div className="grid gap-6">
      <SourceCards />
      <nav aria-label="Phần của đối soát & tiếp nhận" className="flex flex-wrap gap-2">
        {SUBS.map((s) => {
          const to = s.value === 'failures' ? '/admin/audit/ingestion' : s.value === 'runs' ? '/admin/audit/reconciliation?view=runs' : '/admin/audit/reconciliation';
          const active = current === s.value;
          return <Link key={s.value} to={to} aria-current={active ? 'page' : undefined} className={`inline-flex min-h-11 items-center gap-2 rounded-full border-[1.5px] px-4 text-sm font-semibold ${active ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:bg-brand-50'}`}><Icon name={s.value === 'items' ? 'swap' : s.value === 'failures' ? 'ban' : 'clock'} size={16} />{s.label}</Link>;
        })}
      </nav>
      {current === 'items' ? <ItemsView key="items" /> : current === 'failures' ? <FailuresView key="failures" /> : <RunsView key="runs" />}
    </div>
  );
}
