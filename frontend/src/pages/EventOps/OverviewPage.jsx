import { Link, useNavigate } from 'react-router-dom';
import { Badge, Button, Card, CardHeader, Icon } from '../../components/ui';
import { DonutRatio, KeyValueList, StatCard } from '../../components/ui/extra';
import { formatMoney } from '../../components/ui/format';
import { opsApi } from './opsApi';
import useLoad from './useLoad';
import { DataState, StaleBanner } from './common';
import { num } from './fmt';
import { EventGate } from './workspace';
import EmailStatusPanel from './EmailStatusPanel';
import OfflineInfo from './OfflineInfo';

function Check({ state, title, hint, to, action }) {
  const navigate = useNavigate();
  const tone = { ok: ['success', 'check', 'Đã xong'], todo: ['danger', 'x', 'Chưa có'], warn: ['warning', 'alert', 'Cần chú ý'], load: ['neutral', 'clock', 'Đang kiểm tra'] }[state];
  return (
    <li className="flex flex-wrap items-center gap-3 border-b border-ink-100 py-3 last:border-0">
      <span className="w-32 shrink-0"><Badge tone={tone[0]} icon={tone[1]}>{tone[2]}</Badge></span>
      <div className="min-w-0 flex-1"><p className="font-semibold text-ink-900">{title}</p>{hint && <p className="text-sm text-ink-600">{hint}</p>}</div>
      {to && state !== 'ok' && <Button variant="secondary" size="sm" iconRight="arrowRight" onClick={() => navigate(to)}>{action}</Button>}
    </li>
  );
}

function Readiness({ event, types, devices }) {
  const info = Boolean(event.name && event.startsAt && event.endsAt);
  const typeState = types.loading && !types.data ? 'load' : types.error ? 'warn' : types.data.length ? 'ok' : 'todo';
  const active = devices.data?.filter((d) => d.status === 'ACTIVE').length ?? 0;
  const devState = devices.loading && !devices.data ? 'load' : devices.error ? 'warn' : active ? 'ok' : 'warn';
  const base = `/manage/events/${event.eventId}`;
  return (
    <Card>
      <CardHeader title="Mức sẵn sàng" description="Tính từ dữ liệu hiện có của sự kiện (không có API riêng)." />
      <ul>
        <Check state={info ? 'ok' : 'todo'} title="Thông tin cơ bản" hint="Tên, giờ bắt đầu và kết thúc." to={`${base}/settings`} action="Mở thiết lập" />
        <Check state={typeState} title="Loại vé" hint={types.data ? `${types.data.length} loại vé` : types.error?.message} to={`${base}/ticket-types`} action="Thêm loại vé" />
        <Check state={devState} title="Thiết bị soát vé" hint={devices.data ? `${active} thiết bị đang hoạt động` : devices.error?.message} to={`${base}/devices`} action="Cấp thiết bị" />
      </ul>
    </Card>
  );
}

function Numbers({ report }) {
  const t = report.totals;
  const r = report.revenue || {};
  const hasReal = (r.realNetCents ?? 0) !== 0;
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard icon="ticket" label="Đã phát hành" value={num(t.ticketsIssued)} hint={`${num(t.guestTickets)} vé mời`} />
        <StatCard icon="scan" label="Đã vào cổng" value={num(t.checkedIn)} hint={`Chưa đến: ${num(t.noShow)}`} />
        <StatCard icon="wallet" label="Đã thu (cả thử nghiệm)" value={formatMoney(t.collectedCents)} hint={`Hoàn: ${formatMoney(t.refundedCents)}`} />
        <StatCard icon="wallet" label="Thuần sau hoàn" value={formatMoney(t.netRevenueCents)} hint="Thu − hoàn" />
      </div>
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Doanh thu theo loại" description="Tiền thật và tiền mô phỏng không bao giờ cộng chung." />
          <KeyValueList columns={2} items={[
            ...(hasReal ? [{ label: 'Doanh thu thật (ròng)', value: formatMoney(r.realNetCents) }] : []),
            { label: 'Thanh toán thử nghiệm (ròng)', value: formatMoney(r.simulatedNetCents) },
            { label: 'Chưa phân loại (ròng)', value: formatMoney(r.unknownNetCents) },
          ]} />
          {!hasReal && <p className="mt-3 text-sm text-ink-600">Chưa ghi nhận doanh thu thật. Mọi khoản thu hiện là “Thanh toán thử nghiệm”, không phải tiền thật.</p>}
        </Card>
        <Card>
          <CardHeader title="Tỷ lệ có mặt" />
          <DonutRatio value={t.attendedEligible ?? 0} total={t.eligibleNow ?? 0} label="Đã vào / vé hợp lệ" caption={`${num(t.attendedEligible)} / ${num(t.eligibleNow)} vé hợp lệ`} />
        </Card>
      </div>
    </>
  );
}

export default function OverviewPage() {
  return <EventGate>{(event) => <Inner event={event} />}</EventGate>;
}

function Inner({ event }) {
  const id = event.eventId;
  const report = useLoad((s) => opsApi.report(id, s), [id]);
  const types = useLoad((s) => opsApi.ticketTypes(id, s), [id]);
  const devices = useLoad((s) => opsApi.devices(id, s), [id]);
  const base = `/manage/events/${id}`;
  return (
    <div className="flex flex-col gap-6">
      <h2 className="sr-only">Tổng quan sự kiện</h2>
      <Readiness event={event} types={types} devices={devices} />
      <section aria-labelledby="ops-numbers" className="flex flex-col gap-4">
        <div className="flex flex-wrap items-end justify-between gap-2">
          <h3 id="ops-numbers" className="text-xl font-semibold text-ink-950">Số liệu</h3>
          {report.data && <p className="text-sm text-ink-600">Số liệu tại {new Date(report.data.generatedAt).toLocaleString('vi-VN')}</p>}
        </div>
        <StaleBanner res={report} label="Số liệu" />
        <DataState res={report} skeleton={4}>{(d) => <Numbers report={d} />}</DataState>
        <p className="text-sm text-ink-600">Xem chi tiết ở <Link className="font-semibold text-brand-700 underline" to={`${base}/reports`}>Báo cáo</Link> hoặc theo dõi cổng ở <Link className="font-semibold text-brand-700 underline" to={`${base}/live`}>Trực tiếp</Link>.</p>
      </section>
      <OfflineInfo />
      <EmailStatusPanel eventId={id} size={5} />
      <p className="text-xs text-ink-500"><Icon name="info" size={14} className="mr-1 inline" />Giá hiển thị theo VND (dữ liệu máy chủ là đơn vị nhỏ nhất, đã chia 100).</p>
    </div>
  );
}
