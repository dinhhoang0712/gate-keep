import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, Icon, Skeleton } from '../../components/ui';
import { DonutRatio, SegmentedControl, StatCard } from '../../components/ui/extra';
import { cx } from '../../components/ui/cx';
import { auditService } from '../../services/auditService';
import { useAudit, useRemote } from './hooks';
import { actionLabel, aggregate, attentionOf, fmtNum, hm, iconOf, needsAttention, relTime, resolveRange, sentence, severityOf, sourceLabel } from './model';
import { BarList, PageError, ResultBadge, Sentence, SeverityMark, StackedBars } from './parts';

const MAX_PAGES = 5; // 5 x 200 rows: bounded on purpose (no stats API; PROPOSED_API #1)
const RANGE_OPTIONS = [{ value: '24h', label: '24 giờ' }, { value: '7d', label: '7 ngày' }, { value: '30d', label: '30 ngày' }];
const RANGE_TEXT = { '24h': '24 giờ qua', '7d': '7 ngày qua', '30d': '30 ngày qua' };

async function loadSample(range, signal) {
  const { from, to } = resolveRange({ range });
  const items = [];
  let cursor = null, pages = 0, last;
  do {
    const body = await auditService.events({ from, to, limit: 200, cursor }, signal);
    items.push(...(body.items || []));
    cursor = body.nextCursor;
    last = body;
    pages += 1;
  } while (cursor && pages < MAX_PAGES);
  return { items, truncated: Boolean(cursor), from: Date.parse(from), to: Date.parse(to), asOf: last?.asOf };
}
async function countOf(params, range, signal) {
  const { from, to } = resolveRange({ range });
  const body = await auditService.events({ from, to, limit: 200, ...params }, signal);
  return { n: body.items.length, more: Boolean(body.nextCursor) };
}

function AttentionCard({ tone, icon, loading, error, count, more, title, text, to, cta, onRetry }) {
  const ring = count > 0 ? { danger: 'border-t-danger-600', warning: 'border-t-warning-600' }[tone] : 'border-t-success-600';
  return (
    <Card padded={false} className={cx('flex flex-col gap-2 border-t-4 p-4', ring)}>
      <div className="flex items-center gap-3">
        <span className={cx('grid size-9 shrink-0 place-items-center rounded-full', count > 0 ? (tone === 'danger' ? 'bg-danger-50 text-danger-800' : 'bg-warning-50 text-warning-800') : 'bg-success-50 text-success-800')}><Icon name={count > 0 ? icon : 'check'} size={18} /></span>
        {loading ? <Skeleton className="h-8 w-16" /> : error ? <p className="text-sm font-semibold text-danger-800">Chưa tải được</p> : (
          <p className="text-3xl font-bold leading-none tabular-nums text-ink-950" style={{ fontFamily: 'var(--font-display, inherit)' }}>{fmtNum(count)}{more ? '+' : ''}</p>
        )}
      </div>
      {!loading && !error && <h3 className="font-sans text-base font-semibold text-ink-900">{title}</h3>}
      <p className="text-sm text-ink-700">{loading ? <Skeleton className="h-4 w-full" /> : error ? error.message : text(count)}</p>
      {error ? <Button variant="ghost" size="sm" onClick={onRetry} icon="refresh" className="self-start">Thử lại</Button>
        : <Link to={to} className="mt-auto inline-flex min-h-11 items-center gap-1 self-start text-sm font-semibold text-brand-700 underline-offset-2 hover:underline">{cta}<Icon name="arrowRight" size={16} /></Link>}
    </Card>
  );
}

function SourceHealth({ status }) {
  const sources = status?.asOf?.sources || [];
  return (
    <Card>
      <CardHeader title="Sức khỏe ghi nhận & đối soát" description="So số bản ghi trung tâm có với số nguồn đã ghi ở lần đối soát gần nhất." actions={<Link to="/admin/audit/reconciliation" className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline">Chi tiết</Link>} />
      <ul className="grid gap-3">
        {sources.map((s) => {
          const cp = s.checkpoint, open = Object.values(s.openItemsByKind || {}).reduce((a, b) => a + Number(b), 0);
          const none = !cp;
          const pct = cp?.sourceEventCount ? Math.min(100, Math.round((Number(cp.centralEventCount) / Number(cp.sourceEventCount)) * 100)) : null;
          const external = s.sourceService === 'audit-service';
          return (
            <li key={s.sourceService} className="rounded-lg border border-ink-200 p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-sm font-semibold text-ink-900">{sourceLabel(s.sourceService)}</p>
                {external ? <Badge tone="neutral" icon="info">Tự ghi, không đối soát</Badge> : none ? <Badge tone="neutral" icon="clock">Chưa đối soát</Badge> : open > 0 ? <Badge tone="warning" icon="alert">{open} mục lệch</Badge> : <Badge tone="success" icon="check">Khớp</Badge>}
              </div>
              <p className="mt-1 text-sm text-ink-700">
                {cp ? `${fmtNum(cp.centralEventCount)}/${fmtNum(cp.sourceEventCount)} bản ghi · đối soát ${relTime(cp.lastCompleteStartedAt)}` : external ? 'Dịch vụ audit tự ghi các lần xem/xuất, không có nguồn bên ngoài để so.' : 'Chưa có lần đối soát hoàn tất nào.'}
                {s.newestEvent && ` · ghi mới nhất ${relTime(s.newestEvent.occurredAt)}`}
              </p>
              {pct !== null && <div className="mt-2 h-2 rounded-full bg-ink-100" role="img" aria-label={`Khớp ${pct}%`}><div className={cx('h-full rounded-full', open > 0 ? 'bg-warning-600' : 'bg-success-600')} style={{ width: `${pct}%` }} /></div>}
            </li>
          );
        })}
        {!sources.length && <li className="text-sm text-ink-600">Chưa có thông tin nguồn.</li>}
      </ul>
      <p className="mt-3 text-xs text-ink-600">&ldquo;Khớp&rdquo; chỉ đúng tại lần đối soát gần nhất; hệ thống không cam kết nhật ký luôn đầy đủ.</p>
    </Card>
  );
}

export default function OverviewTab() {
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const { status, reportAsOf } = useAudit();
  const range = RANGE_TEXT[params.get('range')] ? params.get('range') : '24h';
  const setRange = (v) => setParams((p) => { const n = new URLSearchParams(p); n.set('range', v); return n; }, { replace: true });
  const sample = useRemote(async (signal) => { const r = await loadSample(range, signal); if (r.asOf) reportAsOf(r.asOf); return r; }, [range]);
  const dup = useRemote((signal) => countOf({ action: 'ADMISSION_DUPLICATE' }, range, signal), [range]);
  const pay = useRemote((signal) => countOf({ action: 'PAYMENT_CAPTURED_OR_CONFIRMED', outcome: 'FAILURE' }, range, signal), [range]);
  const attention = attentionOf(status.data);
  const toLog = (q) => navigate(`/admin/audit/events?${new URLSearchParams({ range, ...q })}`);

  const fatal = [sample.error, status.error].find((e) => e && ['denied', 'locked', 'expired'].includes(e.kind));
  if (fatal) return <PageError error={fatal} />;

  const data = sample.data;
  const agg = data && data.items.length ? aggregate(data.items, { from: data.truncated ? Math.min(...data.items.map((e) => Date.parse(e.occurredAt))) : data.from, to: data.to }) : null;
  const ok = agg?.byOutcome.SUCCESS || 0;
  const pctOk = agg ? Math.round((ok / agg.total) * 1000) / 10 : null;
  const recent = data ? data.items.filter((e) => needsAttention(e)).slice(0, 5) : [];
  const oldest = data?.items.length ? data.items[data.items.length - 1].occurredAt : null;

  return (
    <div className="grid gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-xl font-[650] text-ink-950">Cần bạn xem</h2>
        <SegmentedControl label="Khoảng thời gian" options={RANGE_OPTIONS} value={range} onChange={setRange} />
      </div>

      <section aria-label="Việc cần xem" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <AttentionCard tone="danger" icon="alert" loading={status.loading && !status.data} error={status.error} onRetry={status.reload} count={attention?.failures ?? 0}
          title={attention?.failures === 1 ? 'lỗi tiếp nhận chưa xử lý' : 'lỗi tiếp nhận chưa xử lý'} text={(n) => (n ? 'Có bản ghi bị trung tâm từ chối và không lưu. Cần báo đội phát triển sửa nguồn.' : 'Không có bản ghi nào bị từ chối khi tiếp nhận.')} to="/admin/audit/ingestion" cta="Xem lỗi tiếp nhận" />
        <AttentionCard tone="warning" icon="refresh" loading={status.loading && !status.data} error={status.error} onRetry={status.reload} count={attention?.items ?? 0}
          title="mục lệch so với nguồn" text={(n) => (n ? 'Nguồn đã ghi nhưng trung tâm chưa có. Một số mục phát lại được an toàn.' : 'Mọi bản ghi nguồn đều khớp ở lần đối soát gần nhất.')} to="/admin/audit/reconciliation" cta="Mở đối soát" />
        <AttentionCard tone="warning" icon="copy" loading={dup.loading} error={dup.error} onRetry={dup.reload} count={dup.data?.n ?? 0} more={dup.data?.more}
          title="vé bị quét trùng" text={(n) => (n ? `Trong ${RANGE_TEXT[range]}. Có thể khách quét lại hoặc vé bị sao chép.` : `Không có lượt quét trùng trong ${RANGE_TEXT[range]}.`)} to={`/admin/audit/events?range=${range}&quick=duplicate`} cta="Xem các lượt quét trùng" />
        <AttentionCard tone="warning" icon="wallet" loading={pay.loading} error={pay.error} onRetry={pay.reload} count={pay.data?.n ?? 0} more={pay.data?.more}
          title="thanh toán lỗi" text={(n) => (n ? `Trong ${RANGE_TEXT[range]}, thanh toán thử nghiệm bị lỗi khi xử lý.` : `Không có thanh toán lỗi trong ${RANGE_TEXT[range]}.`)} to={`/admin/audit/events?range=${range}&quick=payfail`} cta="Xem thanh toán lỗi" />
      </section>

      {sample.error ? <PageError error={sample.error} onRetry={sample.reload} title="Chưa tải được số liệu tổng quan" /> : (
        <>
          {data?.truncated && (
            <Alert tone="info" title={`Biểu đồ dựa trên ${fmtNum(data.items.length)} bản ghi mới nhất`}>
              Khoảng {RANGE_TEXT[range]} có nhiều hơn số này, nên các con số bên dưới chỉ phản ánh từ {hm(oldest)} trở lại (đã tải tối đa {MAX_PAGES * 200}). Số tổng đầy đủ cần API thống kê (chưa hỗ trợ). Bốn thẻ ở trên là số đếm riêng.
            </Alert>
          )}
          <section aria-label="Số liệu chính" className="grid grid-cols-2 gap-4 xl:grid-cols-4">
            <StatCard label={data?.truncated ? 'Bản ghi đã tải' : `Bản ghi (${RANGE_TEXT[range]})`} icon="menu" loading={sample.loading} value={agg ? fmtNum(agg.total) : '0'} hint={data?.truncated ? 'mới nhất, đã giới hạn' : 'đếm từ danh sách'} />
            <StatCard label="Thành công" icon="check" loading={sample.loading} value={pctOk === null ? '–' : `${String(pctOk).replace('.', ',')}%`} hint={agg ? `${fmtNum(ok)} bản ghi` : 'chưa có dữ liệu'} />
            <StatCard label="Bị từ chối" icon="ban" loading={sample.loading} value={fmtNum(agg?.byOutcome.DENIED || 0)} hint="quyền hoặc chính sách không cho phép" />
            <StatCard label="Thất bại" icon="alert" loading={sample.loading} value={fmtNum(agg?.byOutcome.FAILURE || 0)} hint="thao tác không thành công" />
          </section>

          {sample.loading ? <Card><Skeleton className="h-56 w-full" /></Card> : !agg ? (
            <EmptyState icon="menu" title={`Chưa có bản ghi trong ${RANGE_TEXT[range]}`} description="Thử mở rộng khoảng thời gian." action={range !== '30d' && <Button variant="secondary" onClick={() => setRange(range === '24h' ? '7d' : '30d')}>Xem {range === '24h' ? '7 ngày' : '30 ngày'}</Button>} />
          ) : (
            <>
              <div className="grid gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
                <Card>
                  <CardHeader title={`Số bản ghi theo ${agg.hourly ? 'giờ' : 'ngày'}`} description="Cột nhỏ đỏ hoặc cam là lúc có nhiều việc bị từ chối hoặc lỗi." />
                  <StackedBars series={agg.series} title={`Số bản ghi theo ${agg.hourly ? 'giờ' : 'ngày'}`} />
                </Card>
                <Card>
                  <CardHeader title="Kết quả chung" description="Phần lớn việc diễn ra bình thường; phần còn lại cần theo dõi." />
                  <DonutRatio label="Kết quả các bản ghi" size={150} centerText={`${String(pctOk).replace('.', ',')}%`}
                    segments={[
                      { label: 'Thành công', value: agg.byOutcome.SUCCESS || 0, cls: 'stroke-success-600' },
                      { label: 'Thất bại', value: agg.byOutcome.FAILURE || 0, cls: 'stroke-warning-600' },
                      { label: 'Bị từ chối', value: agg.byOutcome.DENIED || 0, cls: 'stroke-danger-600' },
                      ...(agg.byOutcome.OBSERVED ? [{ label: 'Chỉ ghi nhận', value: agg.byOutcome.OBSERVED, cls: 'stroke-info-600' }] : []),
                    ]} className="flex-col sm:flex-row lg:flex-col" />
                </Card>
              </div>
              <div className="grid gap-6 lg:grid-cols-2">
                <Card>
                  <CardHeader title={`Việc xảy ra nhiều nhất (${data.truncated ? 'trong mẫu' : RANGE_TEXT[range]})`} actions={<Link to={`/admin/audit/events?range=${range}`} className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline">Mở nhật ký</Link>} />
                  <BarList rows={agg.topActions.map((a) => ({ key: a.action, label: actionLabel(a.action), code: a.action, n: a.n }))} onPick={(r) => toLog({ action: r.key })} />
                </Card>
                <SourceHealth status={status.data} />
              </div>
              <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]">
                <Card>
                  <CardHeader title="Người hoạt động nhiều nhất" description="Chỉ có mã người (API không trả tên)." />
                  <ol className="grid gap-1">
                    {agg.topActors.map((a) => (
                      <li key={`${a.type}${a.id}`}>
                        {a.id && a.type !== 'SYSTEM' ? (
                          <Link to={`/admin/audit/trace?mode=actor&id=${encodeURIComponent(a.id)}`} className="flex min-h-11 items-center justify-between gap-3 rounded-md px-2 text-sm hover:bg-brand-50"><span className="min-w-0 truncate font-semibold text-ink-900">{a.name}</span><span className="font-semibold tabular-nums">{fmtNum(a.n)}</span></Link>
                        ) : <div className="flex min-h-11 items-center justify-between gap-3 px-2 text-sm"><span className="font-semibold text-ink-900">{a.name}</span><span className="font-semibold tabular-nums">{fmtNum(a.n)}</span></div>}
                      </li>
                    ))}
                  </ol>
                </Card>
                <Card padded={false}>
                  <div className="p-4 sm:p-6 sm:pb-3"><CardHeader title="Việc đáng chú ý gần đây" actions={<Link to={`/admin/audit/events?range=${range}&quick=attention`} className="text-sm font-semibold text-brand-700 underline-offset-2 hover:underline">Xem tất cả cần xem xét</Link>} /></div>
                  {recent.length === 0 ? <p className="px-6 pb-6 text-sm text-ink-700">Không có việc bị từ chối hoặc lỗi trong số bản ghi đã tải.</p> : (
                    <ul className="divide-y divide-ink-100">
                      {recent.map((e) => (
                        <li key={e.eventId}>
                          <Link to={`/admin/audit/events/${e.eventId}?range=${range}`} className="flex items-start gap-3 px-4 py-3 hover:bg-brand-50 sm:px-6">
                            <SeverityMark severity={severityOf(e)} icon={iconOf(e)} />
                            <span className="min-w-0 flex-1"><span className="block text-sm"><Sentence parts={sentence(e)} /></span><span className="mt-1 flex flex-wrap items-center gap-2 text-xs text-ink-600"><ResultBadge severity={severityOf(e)} outcome={e.outcome} always /><span>{hm(e.occurredAt)} · {relTime(e.occurredAt)}</span></span></span>
                            <Icon name="chevronRight" size={18} className="mt-2 shrink-0 text-ink-400" />
                          </Link>
                        </li>
                      ))}
                    </ul>
                  )}
                </Card>
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
}
