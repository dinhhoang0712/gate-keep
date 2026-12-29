import { useState } from 'react';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, Select, Table, useToast } from '../../components/ui';
import { Checkbox } from '../../components/ui';
import { BarChart, ConfirmDialog, LineChart, StatCard } from '../../components/ui/extra';
import { formatMoney } from '../../components/ui/format';
import { classify, opsApi, saveBlob } from './opsApi';
import useLoad from './useLoad';
import { DataState, StaleBanner } from './common';
import { dm, hhmm, num } from './fmt';
import { EventGate } from './workspace';

const DAYS = [{ value: '7', label: '7 ngày' }, { value: '30', label: '30 ngày' }, { value: '90', label: '90 ngày' }];
const CLASS_LABEL = { REAL: ['success', 'check', 'Tiền thật'], SIMULATED: ['info', 'info', 'Thanh toán thử nghiệm'], NO_MONEY: ['neutral', 'minus', 'Không có tiền'], UNKNOWN: ['warning', 'help', 'Chưa phân loại'] };
const PAY_STATUS = { COMPLETED: 'Hoàn tất', PAID: 'Đã thanh toán', REFUNDED: 'Đã hoàn', REFUND_REQUIRED: 'Cần hoàn tiền', FAILED: 'Thất bại', PENDING: 'Đang chờ', EXPIRED: 'Hết hạn', CANCELLED: 'Đã hủy' };
const vnd = (cents) => Math.round((cents ?? 0) / 100); // DEC-M11: cents/100, chart axes in whole dong
const fmtVnd = (v) => `${new Intl.NumberFormat('vi-VN').format(v)} ₫`;

export default function ReportsPage() {
  return <EventGate>{(event) => <Inner event={event} />}</EventGate>;
}

function delta(cur, prev, money = false) {
  if (prev === undefined || prev === null) return undefined;
  const d = cur - prev;
  const text = `${d > 0 ? '+' : d < 0 ? '−' : ''}${money ? formatMoney(Math.abs(d)) : num(Math.abs(d))} so với kỳ trước`;
  return { text, direction: d > 0 ? 'up' : d < 0 ? 'down' : 'flat' };
}

function Inner({ event }) {
  const id = event.eventId;
  const [days, setDays] = useState('30'), [compare, setCompare] = useState(false);
  const report = useLoad((s) => opsApi.report(id, s), [id]);
  const sales = useLoad((s) => opsApi.salesAnalytics(id, Number(days), compare, s), [id, days, compare]);
  const timeline = useLoad((s) => opsApi.timeline(id, 30, s), [id]);
  return (
    <div className="flex flex-col gap-8">
      <h2 className="sr-only">Báo cáo sự kiện</h2>
      <Alert tone="info" title="Đang dùng thanh toán thử nghiệm">Mọi khoản thu hiện ghi nhận là “Thanh toán thử nghiệm”, không phải tiền thật. Tiền thật và tiền mô phỏng luôn tách riêng.</Alert>

      <section aria-labelledby="rp-sales" className="flex flex-col gap-4">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div><h3 id="rp-sales" className="text-xl font-semibold text-ink-950">Bán hàng theo thời gian</h3>
            {sales.data && <p className="text-sm text-ink-600">Số liệu tại {new Date(sales.data.asOf).toLocaleString('vi-VN')} · múi giờ {sales.data.timezone}</p>}</div>
          <div className="flex flex-wrap items-end gap-4">
            <Select label="Khoảng thời gian" value={days} onChange={(e) => setDays(e.target.value)} options={DAYS} wrapperClassName="min-w-36" />
            <Checkbox label="So sánh kỳ trước" checked={compare} onChange={(e) => setCompare(e.target.checked)} />
          </div>
        </div>
        <StaleBanner res={sales} label="Số liệu bán hàng" />
        <DataState res={sales} skeleton={4} unsupported={{ title: 'Phân tích bán hàng', gap: 'T69', note: 'Máy chủ chưa cung cấp phân tích theo ngày.' }}>
          {(d) => <Sales d={d} days={Number(days)} />}
        </DataState>
      </section>

      <section aria-labelledby="rp-types" className="flex flex-col gap-4">
        <h3 id="rp-types" className="text-xl font-semibold text-ink-950">Theo loại vé</h3>
        <StaleBanner res={report} label="Báo cáo" />
        <DataState res={report} skeleton={4}>{(r) => <Types r={r} />}</DataState>
      </section>

      <section aria-labelledby="rp-checkin" className="flex flex-col gap-4">
        <h3 id="rp-checkin" className="text-xl font-semibold text-ink-950">Vào cổng theo thời gian</h3>
        <DataState res={timeline} isEmpty={(d) => !d.length} empty={<EmptyState icon="scan" title="Chưa có lượt quét nào" description="Biểu đồ sẽ có khi sự kiện bắt đầu soát vé." />}>
          {(rows) => <CheckinRate rows={rows} eligible={report.data?.totals?.eligibleNow} />}
        </DataState>
      </section>

      <section aria-labelledby="rp-pay" className="flex flex-col gap-4">
        <h3 id="rp-pay" className="text-xl font-semibold text-ink-950">Thanh toán</h3>
        <DataState res={report} skeleton={3}>{(r) => <Payments r={r} />}</DataState>
      </section>

      <Exports eventId={id} />
    </div>
  );
}

function Sales({ d, days }) {
  const t = d.totals, p = d.previousTotals;
  const rows = d.daily;
  const labels = rows.map((r) => dm(`${r.date}T12:00:00+07:00`));
  const empty = t.ticketsSold + t.freeTickets + t.views === 0;
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <StatCard icon="ticket" label="Vé bán (trả tiền)" value={num(t.ticketsSold)} delta={delta(t.ticketsSold, p?.ticketsSold)} hint={`${num(t.freeTickets)} vé miễn phí`} />
        <StatCard icon="wallet" label="Đã thu" value={formatMoney(t.collectedCents)} delta={delta(t.collectedCents, p?.collectedCents, true)} hint="Gồm thanh toán thử nghiệm" />
        <StatCard icon="undo" label="Đã hoàn" value={formatMoney(t.refundedCents)} delta={p ? delta(t.refundedCents, p.refundedCents, true) : undefined} />
        <StatCard icon="user" label="Lượt xem" value={num(t.views)} delta={delta(t.views, p?.views)} hint="Chỉ tính lượt có mã khử trùng" />
      </div>
      {empty ? <EmptyState icon="ticket" title={`Chưa có dữ liệu bán trong ${days} ngày`} description="Biểu đồ sẽ hiện khi có lượt xem hoặc đơn hàng." /> : (
        <div className="grid gap-4 lg:grid-cols-2">
          <Card><CardHeader title="Vé bán theo ngày" /><LineChart title={`Vé bán mỗi ngày trong ${days} ngày`} unit="vé" labels={labels} area={false}
            series={[{ name: 'Vé trả tiền', values: rows.map((r) => r.ticketsSold) }, { name: 'Vé miễn phí', values: rows.map((r) => r.freeTickets) }]} /></Card>
          <Card><CardHeader title="Thu theo ngày" description="Đơn vị ₫. Gồm thanh toán thử nghiệm." /><BarChart title={`Số tiền thu mỗi ngày trong ${days} ngày`} unit="₫" formatValue={fmtVnd}
            data={rows.map((r, i) => ({ label: labels[i], value: vnd(r.revenueCents) }))} /></Card>
        </div>
      )}
    </>
  );
}

function Types({ r }) {
  const cols = [
    { key: 'name', header: 'Loại vé', primary: true, render: (t) => <span className="font-semibold">{t.name}</span> },
    { key: 'price', header: 'Giá', align: 'right', render: (t) => formatMoney(t.priceCents, { freeLabel: true }) },
    { key: 'quota', header: 'Hạn mức', align: 'right', render: (t) => num(t.quota) },
    { key: 'issued', header: 'Đã phát', align: 'right', render: (t) => num(t.issued) },
    { key: 'reserved', header: 'Giữ chỗ', align: 'right', render: (t) => num(t.reserved) },
    { key: 'remaining', header: 'Còn lại', align: 'right', render: (t) => num(t.remaining) },
    { key: 'guests', header: 'Vé mời', align: 'right', render: (t) => num(t.guests) },
    { key: 'in', header: 'Đã vào', align: 'right', render: (t) => num(t.checkedIn) },
    { key: 'rv', header: 'Hoàn / Hủy', align: 'right', render: (t) => `${num(t.refunded)} / ${num(t.voided)}` },
    { key: 'rev', header: 'Tiền thu', align: 'right', render: (t) => formatMoney(t.revenueCents) },
  ];
  const t = r.totals;
  return (
    <>
      <div className="grid gap-4 lg:grid-cols-2">
        <Card><CardHeader title="Tỷ trọng vé đã phát" description="Số vé đã phát hành theo loại." />
          <BarChart title="Vé đã phát theo loại vé" unit="vé" data={r.ticketTypes.map((x) => ({ label: x.name.length > 10 ? `${x.name.slice(0, 9)}…` : x.name, value: x.issued }))} emptyText="Chưa có loại vé nào." /></Card>
        <Card><CardHeader title="Tổng hợp" />
          <dl className="grid grid-cols-2 gap-4">
            {[['Đã phát hành', num(t.ticketsIssued)], ['Vé mời', num(t.guestTickets)], ['Đã vào', num(t.checkedIn)], ['Chưa đến', num(t.noShow)], ['Hoàn', num(t.refunded)], ['Vô hiệu', num(t.voided)], ['Giảm giá coupon', formatMoney(t.couponDiscountCents)], ['Thu − hoàn', formatMoney(t.netRevenueCents)]].map(([k, v]) => (
              <div key={k}><dt className="text-sm text-ink-600">{k}</dt><dd className="text-lg font-bold tabular-nums text-ink-950">{v}</dd></div>))}
          </dl>
          {t.refundRequiredCount > 0 && <Alert tone="warning" className="mt-4" title="Có khoản cần hoàn tiền">{num(t.refundRequiredCount)} khoản, {formatMoney(t.refundRequiredCents)} chưa được nhà cung cấp xác nhận hoàn.</Alert>}
        </Card>
      </div>
      <Table caption="Báo cáo theo loại vé" columns={cols} rows={r.ticketTypes} getRowKey={(x) => x.ticketTypeId} empty={<EmptyState icon="ticket" title="Chưa có loại vé" description="Thêm loại vé để có báo cáo." />} />
      <p className="text-sm text-ink-600">Số liệu tại {new Date(r.generatedAt).toLocaleString('vi-VN')}.</p>
    </>
  );
}

function CheckinRate({ rows, eligible }) {
  const labels = rows.map((r) => `${dm(r.bucketStart)} ${hhmm(r.bucketStart)}`);
  const cumulative = rows.map((_, i) => { const run = rows.slice(0, i + 1).reduce((a, x) => a + x.accepted, 0); return eligible ? Math.round((run / eligible) * 1000) / 10 : run; });
  return (
    <Card>
      <CardHeader title={eligible ? 'Lượt vào lũy kế so với vé hợp lệ' : 'Lượt vào lũy kế'} description={eligible ? `Tính theo lượt vào được chấp nhận chia cho ${num(eligible)} vé hợp lệ; vé nhiều lượt vào có thể làm vượt 100%.` : 'Chưa có số vé hợp lệ để tính tỷ lệ.'} />
      <LineChart title="Tỷ lệ vào cổng lũy kế theo thời gian" unit={eligible ? '%' : 'lượt'} labels={labels} series={[{ name: eligible ? 'Tỷ lệ lũy kế (%)' : 'Lượt vào lũy kế', values: cumulative }]} />
    </Card>
  );
}

function Payments({ r }) {
  const split = r.revenue || {};
  const hasReal = (split.realNetCents ?? 0) !== 0 || r.payments.some((x) => x.revenueClass === 'REAL');
  const cols = [
    { key: 'cls', header: 'Phân loại', primary: true, render: (x) => { const [tone, icon, label] = CLASS_LABEL[x.revenueClass] || CLASS_LABEL.UNKNOWN; return <Badge tone={tone} icon={icon}>{label}</Badge>; } },
    { key: 'prov', header: 'Phương thức', render: (x) => `${x.provider}${x.environment ? ` · ${x.environment}` : ''}` },
    { key: 'st', header: 'Trạng thái', render: (x) => PAY_STATUS[x.status] || x.status },
    { key: 'n', header: 'Số giao dịch', align: 'right', render: (x) => num(x.count) },
    { key: 'amt', header: 'Số tiền', align: 'right', render: (x) => formatMoney(x.amountCents) },
  ];
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-3">
        {hasReal && <StatCard icon="wallet" label="Doanh thu thật (ròng)" value={formatMoney(split.realNetCents)} />}
        <StatCard icon="wallet" label="Thanh toán thử nghiệm (ròng)" value={formatMoney(split.simulatedNetCents)} hint="Không phải tiền thật" />
        <StatCard icon="help" label="Chưa phân loại (ròng)" value={formatMoney(split.unknownNetCents)} />
      </div>
      <Table caption="Thanh toán theo phương thức" columns={cols} rows={r.payments} getRowKey={(x) => `${x.provider}-${x.environment}-${x.revenueClass}-${x.status}`}
        empty={<EmptyState icon="wallet" title="Chưa có giao dịch" description="Khi có đơn hàng, giao dịch sẽ được tổng hợp theo phương thức ở đây." />} />
    </>
  );
}

function Exports({ eventId }) {
  const toast = useToast();
  const [pending, setPending] = useState(null), [error, setError] = useState('');
  const LABEL = { attendees: 'danh sách người tham dự', payments: 'danh sách thanh toán' };
  const run = async () => {
    setError('');
    try { const blob = await opsApi.csv(eventId, pending); saveBlob(blob, `${pending}-${eventId}.csv`); toast({ tone: 'success', title: `Đã tạo tệp ${LABEL[pending]}` }); setPending(null); }
    catch (err) { const c = classify(err); setError(c.kind === 'forbidden' ? 'Bạn không có quyền xuất tệp này.' : c.message); }
  };
  return (
    <Card>
      <CardHeader title="Xuất CSV" description="Tệp UTF-8 có BOM, mở được bằng Excel. Việc xuất được ghi vào nhật ký kiểm toán." />
      <div className="flex flex-wrap gap-3">
        <Button variant="secondary" icon="users" onClick={() => { setError(''); setPending('attendees'); }}>Tải danh sách người tham dự</Button>
        <Button variant="secondary" icon="wallet" onClick={() => { setError(''); setPending('payments'); }}>Tải danh sách thanh toán</Button>
      </div>
      <ConfirmDialog open={Boolean(pending)} onClose={() => setPending(null)} onConfirm={run} tone="primary" title={`Tải ${LABEL[pending] ?? ''}?`} confirmLabel="Tạo và tải tệp" cancelLabel="Hủy" error={error}
        description="Tệp có thông tin cá nhân của người tham dự. Chỉ dùng cho tổ chức sự kiện."
        consequences={['Máy chủ tạo tệp CSV cho toàn bộ sự kiện.', 'Lượt xuất được ghi nhật ký kiểm toán.']} />
    </Card>
  );
}
