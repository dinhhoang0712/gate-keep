import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Alert, Badge, Card, CardHeader, EmptyState, ErrorState, Icon, PageHeader, Skeleton, Table, formatMoney } from '../../components/ui';
import { BarChart, LineChart, SegmentedControl, StatCard } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { api } from './workspaceApi';
import { useAsync } from './useAsync';
import { DASHBOARD_DAYS, attendancePercent, attentionView, barWidths, compareDelta, phaseInfo, severityInfo, soldPercent } from './dashboardUtils';

const nf = new Intl.NumberFormat('vi-VN');
const dm = (iso) => { const [, m, d] = String(iso).split('-'); return `${d}/${m}`; };
const ATTENTION_SHOWN = 6;

function Numbers({ d, days }) {
  const sold = d.totals.ticketsSold + d.totals.freeTickets;
  const soldBefore = d.previousTotals.ticketsSold + d.previousTotals.freeTickets;
  const att = attendancePercent(d.attendance);
  const ev = d.events;
  return (
    <section aria-label="Số liệu chính" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <StatCard icon="calendar" label="Sự kiện" value={nf.format(ev.total)}
        hint={`${nf.format(ev.live)} đang diễn ra · ${nf.format(ev.upcoming)} sắp tới · ${nf.format(ev.ended)} đã xong · ${nf.format(ev.draft)} nháp`} />
      <StatCard icon="ticket" label={`Vé phát hành (${days} ngày)`} value={nf.format(sold)}
        hint={`${nf.format(d.totals.ticketsSold)} trả phí · ${nf.format(d.totals.freeTickets)} miễn phí`} delta={compareDelta(sold, soldBefore, days)} />
      <StatCard icon="wallet" label={`Doanh thu thuần (${days} ngày)`} value={formatMoney(d.totals.netCents)}
        hint={`Tiền thật ${formatMoney(d.revenue.realNetCents)} · thử nghiệm ${formatMoney(d.revenue.simulatedNetCents)}`} delta={compareDelta(d.totals.netCents, d.previousTotals.netCents, days)} />
      <StatCard icon="scan" label="Tỷ lệ có mặt" value={att === null ? '–' : `${att}%`}
        hint={att === null ? 'Chưa có sự kiện nào đã diễn ra' : `${nf.format(d.attendance.attended)}/${nf.format(d.attendance.eligible)} vé · ${nf.format(d.attendance.endedEvents)} sự kiện đã diễn ra`} />
    </section>
  );
}

function Charts({ d, days }) {
  const labels = d.daily.map((p) => dm(p.date));
  const empty = d.totals.ticketsSold + d.totals.freeTickets === 0 && d.totals.collectedCents === 0;
  return (
    <section aria-labelledby="dash-charts" className="space-y-4">
      <h2 id="dash-charts" className="text-lg font-semibold text-ink-950">Doanh số {days} ngày gần nhất</h2>
      {empty
        ? <Alert tone="info">Chưa có giao dịch trong {days} ngày qua.</Alert>
        : <div className="grid gap-4 xl:grid-cols-2">
          <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card">
            <LineChart title="Vé phát hành mỗi ngày" labels={labels} unit="vé" formatValue={(v) => nf.format(v)}
              series={[{ name: 'Vé trả phí', values: d.daily.map((p) => p.ticketsSold) }, { name: 'Vé miễn phí', values: d.daily.map((p) => p.freeTickets) }]} />
          </div>
          <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card">
            <BarChart title="Doanh thu thuần mỗi ngày (VNĐ)" unit="₫" formatValue={(v) => nf.format(v)}
              data={d.daily.map((p) => ({ label: dm(p.date), value: Math.round(p.netCents / 100) }))} />
          </div>
        </div>}
      <p className="text-xs text-ink-600">Ngày theo múi giờ {d.timezone}. Thu theo ngày thanh toán xác nhận, hoàn theo ngày hoàn tiền xác nhận; không gồm vé mời. Tiền thật và tiền thử nghiệm không bao giờ cộng chung.</p>
    </section>
  );
}

function TopEvents({ d, days }) {
  const widths = barWidths(d.topEvents);
  return (
    <Card>
      <CardHeader title="Doanh thu theo sự kiện" description={`Top ${d.topEvents.length || 5} trong ${days} ngày, sau hoàn tiền.`} />
      {d.topEvents.length === 0
        ? <p className="text-sm text-ink-600">Chưa có sự kiện nào có doanh thu trong khoảng này.</p>
        : <ol className="flex flex-col gap-3">
          {d.topEvents.map((t, i) => (
            <li key={t.eventId}>
              <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                <Link to={`/manage/events/${encodeURIComponent(t.eventId)}/reports`} className="min-w-0 break-words font-semibold text-ink-900 hover:text-brand-800 hover:underline">{i + 1}. {t.name}</Link>
                <span className="tabular-nums text-sm font-semibold text-ink-900">{formatMoney(t.netCents)}</span>
              </div>
              <div className="mt-1 h-2 rounded-full bg-ink-100" aria-hidden="true"><div className="h-2 rounded-full bg-brand-600" style={{ width: `${widths[i]}%` }} /></div>
              <p className="mt-0.5 text-xs text-ink-600">{nf.format(t.ticketsSold)} vé trả phí</p>
            </li>
          ))}
        </ol>}
    </Card>
  );
}

function Attention({ items }) {
  const [all, setAll] = useState(false);
  const shown = all ? items : items.slice(0, ATTENTION_SHOWN);
  return (
    <Card>
      <CardHeader title="Cần chú ý" description="Việc nên xử lý trước. Sắp theo mức độ gấp rồi đến ngày diễn ra." />
      {items.length === 0
        ? <p className="flex items-center gap-2 text-sm text-ink-700"><Icon name="check" size={18} className="text-success-700" />Không có việc nào cần xử lý lúc này.</p>
        : <>
          <ul>
            {shown.map((a, i) => {
              const v = attentionView(a), s = severityInfo(a.severity);
              return (
                <li key={`${a.kind}-${a.eventId}-${a.ticketType ?? ''}-${i}`} className="flex flex-wrap items-center gap-3 border-b border-ink-100 py-3 last:border-0">
                  <span className="w-24 shrink-0"><Badge tone={s.tone} icon={s.icon}>{s.label}</Badge></span>
                  <div className="min-w-[14rem] flex-1">
                    <p className="font-semibold text-ink-900">{v.title}</p>
                    <p className="text-sm text-ink-600">{a.eventName} · {formatDateTime(a.startsAt)}</p>
                  </div>
                  <Link to={v.to} className="inline-flex min-h-11 items-center gap-1 rounded-md border border-ink-300 px-3 text-sm font-semibold text-brand-800 hover:bg-ink-50">{v.action}<Icon name="arrowRight" size={14} /></Link>
                </li>
              );
            })}
          </ul>
          {items.length > ATTENTION_SHOWN && (
            <button type="button" onClick={() => setAll((v) => !v)} className="mt-2 min-h-11 text-sm font-semibold text-brand-700 hover:underline">
              {all ? 'Thu gọn' : `Xem thêm ${items.length - ATTENTION_SHOWN} việc`}
            </button>)}
        </>}
    </Card>
  );
}

function EventTable({ d }) {
  const columns = useMemo(() => [
    { key: 'name', header: 'Sự kiện', primary: true, render: (e) => <Link to={`/manage/events/${encodeURIComponent(e.eventId)}`} className="min-w-0 break-words font-semibold text-ink-900 hover:text-brand-800 hover:underline">{e.name}</Link> },
    { key: 'phase', header: 'Giai đoạn', render: (e) => { const p = phaseInfo(e.phase); return <Badge tone={p.tone} icon={p.icon}>{p.label}</Badge>; } },
    { key: 'startsAt', header: 'Bắt đầu', render: (e) => formatDateTime(e.startsAt) },
    { key: 'sold', header: 'Vé đã bán', render: (e) => {
      const pct = soldPercent(e);
      if (pct === null) return <span className="text-ink-600">Chưa có loại vé</span>;
      return (
        <div className="min-w-32">
          <p className="text-sm tabular-nums">{nf.format(e.issued)}/{nf.format(e.quota)} <span className="text-ink-600">({pct}%)</span></p>
          <div className="mt-1 h-1.5 rounded-full bg-ink-100" role="progressbar" aria-label={`Đã bán ${pct}%`} aria-valuemin={0} aria-valuemax={100} aria-valuenow={pct}><div className="h-1.5 rounded-full bg-brand-600" style={{ width: `${pct}%` }} /></div>
        </div>);
    } },
    { key: 'net', header: 'Doanh thu', align: 'right', render: (e) => <span className="tabular-nums">{formatMoney(e.netRevenueCents)}</span> },
  ], []);
  return (
    <section aria-labelledby="dash-events" className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <h2 id="dash-events" className="text-lg font-semibold text-ink-950">Sự kiện</h2>
        <Link to="/manage" className="min-h-11 text-sm font-semibold text-brand-700 hover:underline">Quản lý tất cả sự kiện</Link>
      </div>
      {d.eventRows.length === 0
        ? <EmptyState icon="calendar" title="Chưa có sự kiện nào" description="Tạo sự kiện đầu tiên, thêm loại vé và xuất bản để bắt đầu bán."
          action={<Link to="/manage/events/new" className="inline-flex min-h-11 items-center rounded-md bg-brand-600 px-5 text-sm font-semibold text-white">Tạo sự kiện</Link>} />
        : <>
          <Table caption="Sự kiện của bạn: đang diễn ra trước, rồi sắp tới, nháp và đã qua" columns={columns} rows={d.eventRows} getRowKey={(e) => e.eventId} />
          {d.events.total > d.eventRows.length && <p className="text-xs text-ink-600">Hiển thị {d.eventRows.length}/{nf.format(d.events.total)} sự kiện. Dùng “Quản lý tất cả sự kiện” để tìm và lọc.</p>}
        </>}
      <p className="text-xs text-ink-600">Doanh thu của sự kiện là tổng đã thu trừ hoàn, tính từ trước đến nay, gồm cả thanh toán thử nghiệm.</p>
    </section>
  );
}

export default function OrganizerDashboard() {
  const [days, setDays] = useState(30);
  const res = useAsync((signal) => api.dashboard(days, signal), [days]);
  const d = res.data;
  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-6">
      <PageHeader title="Bảng điều khiển" description="Tổng hợp mọi sự kiện bạn tổ chức: doanh số, việc cần xử lý và tình hình từng sự kiện."
        actions={<div className="flex flex-wrap items-center gap-3">
          <SegmentedControl label="Khoảng thời gian" size="sm" value={days} onChange={setDays} options={DASHBOARD_DAYS.map((n) => ({ value: n, label: `${n} ngày` }))} />
          <Link to="/manage/events/new" className="inline-flex min-h-11 items-center gap-2 rounded-md bg-brand-600 px-5 text-sm font-semibold text-white hover:bg-brand-700">Tạo sự kiện</Link>
        </div>} />
      {res.loading && !d && <Skeleton lines={8} label="Đang tải bảng điều khiển" />}
      {res.error && <ErrorState title="Không tải được bảng điều khiển" description={res.error.message} onRetry={res.reload} />}
      {d && (
        <div className="flex flex-col gap-6" aria-busy={res.loading}>
          {d.scope === 'ALL' && <Alert tone="info">Bạn đang xem với quyền quản trị viên nên số liệu gồm sự kiện của mọi nhà tổ chức.</Alert>}
          <p className="text-sm text-ink-600">Số liệu tại {new Date(d.generatedAt).toLocaleString('vi-VN')}</p>
          <Numbers d={d} days={days} />
          <Charts d={d} days={days} />
          <div className="grid gap-4 xl:grid-cols-3">
            <div className="xl:col-span-2"><Attention items={d.attention} /></div>
            <TopEvents d={d} days={days} />
          </div>
          <EventTable d={d} />
        </div>)}
    </div>
  );
}
