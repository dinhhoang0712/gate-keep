import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, Input, Select, Skeleton } from '../../components/ui';
import { SegmentedControl, StatCard, Timeline } from '../../components/ui/extra';
import { auditService } from '../../services/auditService';
import { useAudit } from './hooks';
import { actorName, auditError, C, duration, fullTime, hm, iconOf, isSafeId, resourceNoun, sentence, severityMeta, severityOf, shortId, sourceLabel, traceSummary } from './model';
import { PageError, RawCode, ResultBadge, Sentence } from './parts';

const MODES = [
  { value: 'corr', label: 'Theo yêu cầu' },
  { value: 'res', label: 'Theo đối tượng' },
  { value: 'actor', label: 'Theo người' },
];
const MODE_HELP = {
  corr: 'Mã truy vết (correlation) nối mọi bước của một yêu cầu qua nhiều dịch vụ: đăng nhập, giữ chỗ, thanh toán... Mở một chuỗi sẽ được ghi lại trong nhật ký.',
  res: 'Mọi bản ghi gắn với một đối tượng (đơn giữ chỗ, thanh toán, thiết bị...). Lượt quét vé gắn với “lượt vào cổng”, mã vé nằm trong chi tiết nên chưa tra được lịch sử riêng của vé (chưa hỗ trợ).',
  actor: 'Mọi việc một người dùng hoặc thiết bị đã làm, mới nhất trước. API chỉ có mã, không có tên.',
};
const SERVICE_TONE = { 'identity-service': 'brand', 'ticketing-platform': 'info', 'audit-service': 'neutral' };
const TIMELINE_TONE = { info: 'neutral', notice: 'info', warning: 'warning', critical: 'danger' };
const RES_TYPES = Object.entries(C.resourceTypes).map(([value, l]) => ({ value, label: `${l[0].toUpperCase()}${l.slice(1)} (${value})` }));

async function loadAll(mode, { id, type }, signal, cursor) {
  const p = cursor ? { cursor } : {};
  if (mode === 'corr') return auditService.correlation(id, p, signal);
  if (mode === 'res') return auditService.resourceTimeline(type, id, p, signal);
  return auditService.actorTimeline(id, p, signal);
}

function gapNote(prev, cur) {
  if (!prev) return null;
  const s = (Date.parse(cur.occurredAt) - Date.parse(prev.occurredAt)) / 1000;
  return s > 60 ? `${duration(s)} sau bước trước` : null;
}

export default function TraceTab() {
  const { correlationId } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const { reportAsOf } = useAudit();
  const mode = correlationId ? 'corr' : (params.get('mode') || 'corr');
  const id = correlationId || params.get('id') || '';
  const type = params.get('type') || '';
  const key = `${mode}|${id}|${type}`;
  const [form, setForm] = useState({ mode, id, type });
  const [state, setState] = useState({ key: null, items: [], cursor: null, loading: false, error: null, more: false });

  useEffect(() => { setForm({ mode, id, type }); }, [mode, id, type]);

  // Fetched ONLY when the URL names a target (the user submitted the form or followed a link): each read is itself recorded by the server.
  useEffect(() => {
    if (!id || (mode === 'res' && !type)) { setState({ key: null, items: [], cursor: null, loading: false, error: null, more: false }); return undefined; }
    const controller = new AbortController();
    setState({ key, items: [], cursor: null, loading: true, error: null, more: false });
    loadAll(mode, { id, type }, controller.signal)
      .then((body) => { if (controller.signal.aborted) return; if (body.asOf) reportAsOf(body.asOf); setState({ key, items: body.items || [], cursor: body.nextCursor || null, loading: false, error: null, more: false }); })
      .catch((e) => { if (!controller.signal.aborted && e?.code !== 'ERR_CANCELED') setState({ key, items: [], cursor: null, loading: false, error: auditError(e), more: false }); });
    return () => controller.abort();
  }, [key]); // eslint-disable-line react-hooks/exhaustive-deps

  const loadMore = useCallback(async () => {
    setState((s) => ({ ...s, more: true }));
    try {
      const body = await loadAll(mode, { id, type }, undefined, state.cursor);
      setState((s) => ({ ...s, items: [...s.items, ...(body.items || [])], cursor: body.nextCursor || null, more: false }));
    } catch (e) { setState((s) => ({ ...s, more: false, error: auditError(e) })); }
  }, [mode, id, type, state.cursor]);

  const submit = (ev) => {
    ev.preventDefault();
    const v = form.id.trim();
    if (!v) return;
    if (form.mode === 'corr') navigate(`/admin/audit/trace/${encodeURIComponent(v)}`);
    else navigate(`/admin/audit/trace?${new URLSearchParams({ mode: form.mode, id: v, ...(form.mode === 'res' && form.type ? { type: form.type } : {}) })}`);
  };
  const idInvalid = form.id.trim() && form.mode === 'corr' && !isSafeId(form.id) ? 'Mã truy vết chỉ gồm chữ, số, dấu . _ : - (tối đa 64 ký tự).' : undefined;
  const canSubmit = form.id.trim() && !idInvalid && (form.mode !== 'res' || form.type);

  const sum = state.items.length ? traceSummary(state.items) : null;
  const ordered = sum ? (mode === 'corr' ? sum.sorted : [...sum.sorted].reverse()) : [];
  const title = mode === 'corr' ? `Chuỗi yêu cầu ${id}` : mode === 'res' ? `${resourceNoun(type)} ${shortId(id)}` : `Người ${shortId(id)}`;

  const items = ordered.map((e, i) => {
    const sev = severityOf(e);
    const prev = mode === 'corr' ? ordered[i - 1] : ordered[i + 1];
    const gap = mode === 'corr' ? gapNote(prev, e) : null;
    const offset = mode === 'corr' ? `+${duration((Date.parse(e.occurredAt) - sum.t0) / 1000)}` : null;
    return {
      id: e.eventId, at: e.occurredAt, tone: TIMELINE_TONE[sev], icon: iconOf(e), toneLabel: severityMeta(sev).label,
      title: <Sentence parts={sentence(e)} />,
      description: [offset && `${offset} từ bước đầu`, gap].filter(Boolean).join(' · ') || undefined,
      meta: (
        <span className="mt-1 flex flex-wrap items-center gap-1.5">
          <Badge tone={SERVICE_TONE[e.sourceService] || 'neutral'}>{sourceLabel(e.sourceService)}</Badge>
          <ResultBadge severity={sev} outcome={e.outcome} />
          <span className="text-xs text-ink-600">{actorName(e)}</span>
          <RawCode action={e.action} />
          <Link to={`/admin/audit/events/${e.eventId}`} className="inline-flex min-h-9 items-center text-xs font-semibold text-brand-700 underline-offset-2 hover:underline">Mở chi tiết<span className="sr-only"> bản ghi {hm(e.occurredAt)}</span></Link>
        </span>
      ),
    };
  });

  return (
    <div className="grid gap-6">
      <Card>
        <CardHeader title="Truy vết" description="Theo một yêu cầu, một đối tượng hoặc một người qua nhiều dịch vụ." />
        <form onSubmit={submit} className="grid gap-4" aria-label="Chọn đối tượng truy vết">
          <SegmentedControl label="Kiểu truy vết" options={MODES} value={form.mode} onChange={(m) => setForm((f) => ({ ...f, mode: m }))} />
          <p className="text-sm text-ink-700">{MODE_HELP[form.mode]}</p>
          <div className="grid gap-3 sm:grid-cols-[minmax(0,12rem)_minmax(0,1fr)_auto] sm:items-end">
            {form.mode === 'res' && <Select label="Loại đối tượng" value={form.type} onChange={(e) => setForm((f) => ({ ...f, type: e.target.value }))} options={RES_TYPES} placeholder="Chọn loại" />}
            <Input wrapperClassName={form.mode === 'res' ? '' : 'sm:col-span-2'} label={form.mode === 'corr' ? 'Mã truy vết' : form.mode === 'res' ? 'Mã đối tượng' : 'Mã người thực hiện'} value={form.id} error={idInvalid}
              onChange={(e) => setForm((f) => ({ ...f, id: e.target.value }))} placeholder={form.mode === 'corr' ? 'ví dụ req-3446a5b1' : 'dán mã (UUID)'} autoComplete="off" spellCheck={false} />
            <Button type="submit" icon="search" disabled={!canSubmit}>Truy vết</Button>
          </div>
        </form>
      </Card>

      {!id || (mode === 'res' && !type) ? (
        <EmptyState icon="arrowRight" title="Chọn thứ cần truy vết" description="Dán mã ở trên, hoặc mở một bản ghi trong Nhật ký rồi chọn “Cả chuỗi xử lý cùng yêu cầu”. Dữ liệu chỉ được tải sau khi bạn bấm, vì mỗi lần xem được ghi lại." action={<Link to="/admin/audit/events" className="font-semibold text-brand-700 underline">Mở Nhật ký</Link>} />
      ) : state.error ? <PageError error={state.error} onRetry={() => navigate(0)} title="Chưa truy vết được" /> : state.loading || state.key !== key ? (
        <Card><div role="status" aria-label="Đang truy vết" className="grid gap-4"><Skeleton className="h-8 w-1/2" />{[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-14 w-full" />)}</div></Card>
      ) : !sum ? (
        <EmptyState icon="search" title="Không có bản ghi nào" description="Mã này không có bản ghi, hoặc mã chưa đúng. Kiểm tra lại rồi thử lại." />
      ) : (
        <>
          <section aria-label="Tóm tắt" className="grid gap-4">
            <h2 className="text-xl font-[650] text-ink-950 break-all">{title}</h2>
            <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
              <StatCard label="Số sự kiện" icon="menu" value={String(sum.count)} hint={state.cursor ? 'đã tải, còn nữa' : undefined} />
              <StatCard label="Dịch vụ tham gia" icon="device" value={String(sum.services.length)} hint={sum.services.map(sourceLabel).join(', ')} />
              <StatCard label={mode === 'corr' ? 'Kéo dài' : 'Trải dài'} icon="clock" value={duration(sum.seconds)} hint={`${hm(sum.t0)} → ${hm(sum.t1)}`} />
              <StatCard label="Mức cao nhất" icon="alert" value={severityMeta(sum.topSeverity).label} hint="theo từ điển sự kiện" />
            </div>
            {sum.story ? (
              <Alert tone="warning" title="Điểm lỗi trong chuỗi">
                <p><strong>{sum.story.point}</strong>{sum.story.reason && ` — ${sum.story.reason}`}</p>
                {sum.story.after && <p className="mt-1">Sau đó: {sum.story.after}</p>}
              </Alert>
            ) : <Alert tone="success" title="Không thấy bước nào bị từ chối hoặc lỗi">Trong các bản ghi đã tải, mọi bước đều thành công.</Alert>}
            {mode === 'corr' && <p className="text-xs text-ink-600">API không trả mã nguyên nhân (causationId) nên chỉ sắp theo thời gian, không vẽ được cây nhân quả. Mở chuỗi này đã được ghi lại trong nhật ký.</p>}
          </section>
          <Card>
            <CardHeader title={mode === 'corr' ? 'Dòng thời gian (cũ đến mới)' : 'Dòng thời gian (mới đến cũ)'} />
            <Timeline items={items} />
            {state.cursor && <div className="mt-4 flex justify-center"><Button variant="secondary" loading={state.more} loadingLabel="Đang tải…" onClick={loadMore}>Tải thêm bản ghi</Button></div>}
            <p className="mt-4 text-xs text-ink-600">Giờ theo múi giờ Việt Nam. Bước đầu: {fullTime(sum.t0)}.</p>
          </Card>
        </>
      )}
    </div>
  );
}
