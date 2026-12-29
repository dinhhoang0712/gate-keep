import { useState } from 'react';
import { Alert, ErrorState, Skeleton, formatMoney } from '../../components/ui';
import { BarChart, LineChart, SegmentedControl, StatCard } from '../../components/ui/extra';
import { api } from './workspaceApi';
import { useAsync } from './useAsync';

const nf = new Intl.NumberFormat('vi-VN');
const dm = (iso) => { const [, m, d] = String(iso).split('-'); return `${d}/${m}`; };

/** T69 sales analytics. Exported for reuse (orgB overview). Revenue = cents/100 (DEC-M11); payments are simulated (MOCK). */
export default function SalesAnalytics({ eventId }) {
  const [days, setDays] = useState(30);
  const res = useAsync((s) => api.analytics(eventId, days, s), [eventId, days]);
  const d = res.data; const daily = d?.daily || [];
  const sold = daily.reduce((n, p) => n + (p.ticketsSold || 0), 0);
  const free = daily.reduce((n, p) => n + (p.freeTickets || 0), 0);
  const revenue = daily.reduce((n, p) => n + (p.revenueCents || 0), 0);
  const labels = daily.map((p) => dm(p.date));
  return (
    <section aria-labelledby="sales-analytics" className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="sales-analytics" className="text-lg font-semibold text-ink-950">Doanh số theo ngày</h2>
        <SegmentedControl label="Khoảng thời gian" size="sm" value={days} onChange={setDays} options={[{ value: 7, label: '7 ngày' }, { value: 30, label: '30 ngày' }, { value: 90, label: '90 ngày' }]} />
      </div>
      {res.loading && !d && <Skeleton lines={5} label="Đang tải biểu đồ doanh số" />}
      {res.error && <ErrorState title="Không tải được doanh số" description={res.error.message} onRetry={res.reload} />}
      {d && <>
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <StatCard label="Lượt xem trang" value={nf.format(d.views ?? 0)} icon="search" />
          <StatCard label="Vé phát hành" value={nf.format(sold + free)} hint={`${nf.format(sold)} trả phí · ${nf.format(free)} miễn phí`} icon="ticket" />
          <StatCard label="Doanh thu" value={formatMoney(revenue)} hint="Thanh toán thử nghiệm" icon="wallet" />
          <StatCard label="Cập nhật" value={d.asOf ? new Date(d.asOf).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' }) : '–'} hint={d.timezone} icon="clock" />
        </div>
        {sold + free === 0 && revenue === 0
          ? <Alert tone="info">Chưa có giao dịch trong {days} ngày qua.</Alert>
          : <div className="grid gap-4 xl:grid-cols-2">
            <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card"><LineChart title="Vé phát hành mỗi ngày" labels={labels} series={[{ name: 'Vé trả phí', values: daily.map((p) => p.ticketsSold ?? 0) }, { name: 'Vé miễn phí', values: daily.map((p) => p.freeTickets ?? 0) }]} unit="vé" formatValue={(v) => nf.format(v)} /></div>
            <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card"><BarChart title="Doanh thu mỗi ngày (VNĐ)" data={daily.map((p) => ({ label: dm(p.date), value: Math.round((p.revenueCents ?? 0) / 100) }))} unit="₫" formatValue={(v) => nf.format(v)} /></div>
          </div>}
        <p className="text-xs text-ink-600">Doanh thu theo ngày hoàn tất thanh toán, múi giờ {d.timezone}; không gồm vé mời. Đây là dữ liệu thanh toán thử nghiệm.</p>
      </>}
    </section>
  );
}
