import { Link } from 'react-router-dom';
import { Alert, Badge, Card, CardHeader, PageHeader } from '../../components/ui';
import { BarChart, DonutRatio, StatCard } from '../../components/ui/extra';
import { devicesApi, eventsApi, offlineApi, paymentsApi, totalOf, userFilterHonored, usersApi } from './api';
import { DESIGNATION_SHORT, DESIGNATION_STATE, EVENT_SHORT, EVENT_STATUS, PAY_STATUS, PAY_STATUS_SHORT, PROVIDER } from './labels';
import { useRemote } from './hooks';
import { settleCounts } from './counts';

const ok = (r) => (r.status === 'fulfilled' ? totalOf(r.value) : null);
const settle = async (jobs) => Object.fromEntries(await Promise.all(Object.entries(jobs).map(async ([k, p]) => [k, ok((await Promise.allSettled([p]))[0])])));
const num = (n) => (n === null || n === undefined ? '–' : new Intl.NumberFormat('vi-VN').format(n));
const bars = (map, labels) => Object.keys(labels).filter((k) => map?.[k] !== null && map?.[k] !== undefined).map((k) => ({ label: labels[k], value: map[k] }));

function ChartCard({ title, description, state, children }) {
  return (
    <Card>
      <CardHeader title={title} description={description} />
      {state.error ? <p role="alert" className="text-sm text-danger-800">Không tải được số liệu. <button type="button" onClick={state.reload} className="font-semibold underline">Thử lại</button></p> : children}
    </Card>
  );
}

export default function AdminOverview() {
  const userCount = async (params, s) => { const r = await usersApi.list({ ...params, size: 20 }, s); if (!userFilterHonored(r.content, params)) throw new Error('filter ignored'); return r; };
  const users = useRemote((s) => settle({ total: usersApi.list({ size: 1 }, s), locked: userCount({ status: 'LOCKED' }, s), organizers: userCount({ role: 'ORGANIZER' }, s), admins: userCount({ role: 'ADMIN' }, s) }), []);
  const events = useRemote((s) => settle({ total: eventsApi.list({ size: 1 }, s), ...Object.fromEntries(Object.keys(EVENT_STATUS).map((k) => [k, eventsApi.list({ status: k, size: 1 }, s)])) }), []);
  const payments = useRemote((s) => settle({ total: paymentsApi.list({ size: 1 }, s), ...Object.fromEntries(Object.keys(PAY_STATUS).map((k) => [`s_${k}`, paymentsApi.list({ status: k, size: 1 }, s)])), ...Object.fromEntries(Object.keys(PROVIDER).map((k) => [`p_${k}`, paymentsApi.list({ provider: k, size: 1 }, s)])) }), []);
  const cases = useRemote((s) => settle({ open: paymentsApi.cases({ state: 'OPEN', size: 1 }, s), overdue: paymentsApi.cases({ overdue: true, size: 1 }, s) }), []);
  const devices = useRemote((s) => devicesApi.list(s), []);
  const offline = useRemote(async (s) => {
    const keys = Object.keys(DESIGNATION_STATE);
    const [all, ...rows] = await Promise.allSettled([offlineApi.list({ size: 1 }, s), ...keys.map((k) => offlineApi.list({ status: k, size: 1 }, s))]);
    return settleCounts(keys, rows, all.status === 'fulfilled' ? all.value.totalElements ?? null : null).counts;
  }, []);

  const u = users.data; const ev = events.data; const pay = payments.data; const c = cases.data; const off = offline.data;
  const devList = Array.isArray(devices.data) ? devices.data : null;
  const devActive = devList ? devList.filter((d) => d.status === 'ACTIVE').length : null;
  const payStatus = pay ? Object.fromEntries(Object.keys(PAY_STATUS).map((k) => [k, pay[`s_${k}`]])) : null;
  const providerSplit = pay ? Object.keys(PROVIDER).map((k) => ({ key: k, value: pay[`p_${k}`] })) : [];
  const attention = [
    { n: c?.overdue, label: 'Hồ sơ tài chính quá hạn', to: '/admin/payments?tab=cases&overdue=1', tone: 'danger', icon: 'alert' },
    { n: c?.open, label: 'Hồ sơ tài chính mới mở', to: '/admin/payments?tab=cases&state=OPEN', tone: 'warning', icon: 'wallet' },
    { n: payStatus?.REFUND_REQUIRED, label: 'Giao dịch chờ hoàn tiền', to: '/admin/payments?status=REFUND_REQUIRED', tone: 'warning', icon: 'undo' },
    { n: u?.locked, label: 'Tài khoản đang bị khóa', to: '/admin/users?status=LOCKED', tone: 'neutral', icon: 'lock' },
    { n: off?.ACTIVE, label: 'Authority offline đang hoạt động', to: '/admin/offline-authority?status=ACTIVE', tone: 'info', icon: 'wifiOff' },
  ];
  const attentionNow = attention.filter((a) => a.n > 0);

  return (
    <>
      <PageHeader title="Tổng quan hệ thống" description="Số liệu thật từ máy chủ, cập nhật mỗi lần mở trang. Số liệu không tải được hiển thị là “–”." breadcrumb={[{ label: 'Quản trị' }, { label: 'Tổng quan' }]} />
      <div className="grid gap-6">
        <section aria-label="Chỉ số chính" className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-6">
          <StatCard label="Người dùng" icon="users" value={num(u?.total)} loading={users.loading && !u} hint={u ? `${num(u.organizers)} nhà tổ chức` : undefined} />
          <StatCard label="Sự kiện" icon="calendar" value={num(ev?.total)} loading={events.loading && !ev} hint={ev ? `${num(ev.PUBLISHED)} đang mở bán` : undefined} />
          <StatCard label="Giao dịch" icon="wallet" value={num(pay?.total)} loading={payments.loading && !pay} hint="Gồm thanh toán thử nghiệm" />
          <StatCard label="Thiết bị cổng" icon="device" value={num(devList?.length)} loading={devices.loading && !devices.data} hint={devList ? `${devActive} đang hoạt động` : undefined} />
          <StatCard label="Authority offline" icon="wifiOff" value={num(off?.ACTIVE)} loading={offline.loading && !off} hint="đang hoạt động" />
          <StatCard label="Hồ sơ tài chính mở" icon="alert" value={num(c?.open)} loading={cases.loading && !c} hint={c && c.overdue ? `${c.overdue} quá hạn` : undefined} />
        </section>

        <Card>
          <CardHeader title="Cần chú ý" description="Việc cần quản trị viên xem xét ngay." />
          {attentionNow.length === 0 && !cases.loading && !users.loading ? <p className="flex items-center gap-2 text-sm text-ink-700"><Badge tone="success" icon="check">Ổn định</Badge>Không có hồ sơ quá hạn hay giao dịch chờ xử lý.</p> : (
            <ul className="grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
              {attentionNow.map((a) => (
                <li key={a.label}><Link to={a.to} className="flex min-h-11 items-center justify-between gap-3 rounded-lg border border-ink-200 px-3 py-2 text-sm hover:border-brand-400 hover:bg-brand-50">
                  <span className="flex items-center gap-2"><Badge tone={a.tone} icon={a.icon}>{num(a.n)}</Badge>{a.label}</span><span aria-hidden="true" className="text-ink-500">›</span></Link></li>
              ))}
            </ul>
          )}
        </Card>

        <div className="grid gap-6 lg:grid-cols-2">
          <ChartCard title="Sự kiện theo trạng thái" description="Tất cả sự kiện, kể cả nháp và đã hủy." state={events}>
            {events.loading && !ev ? <p className="text-sm text-ink-600" role="status">Đang tải…</p> : <BarChart title="Số sự kiện theo trạng thái" data={bars(ev, EVENT_SHORT)} unit="sự kiện" height={200} />}
          </ChartCard>
          <ChartCard title="Giao dịch theo trạng thái" description="Gồm giao dịch thử nghiệm; không phải doanh thu thật." state={payments}>
            {payments.loading && !pay ? <p className="text-sm text-ink-600" role="status">Đang tải…</p> : <BarChart title="Số giao dịch theo trạng thái" data={bars(payStatus, PAY_STATUS_SHORT)} unit="giao dịch" height={200} />}
          </ChartCard>
          <ChartCard title="Giao dịch theo hình thức" description="Thanh toán thử nghiệm tách riêng khỏi dữ liệu VNPay lịch sử." state={payments}>
            {pay && providerSplit.every((p) => p.value !== null) ? (
              <DonutRatio label="Giao dịch theo hình thức" segments={providerSplit.map((p, i) => ({ label: PROVIDER[p.key], value: p.value, cls: ['stroke-brand-600', 'stroke-accent-400', 'stroke-ink-400'][i] }))} centerText={num(pay.total)} caption="giao dịch" />
            ) : <p className="text-sm text-ink-600">{payments.loading ? 'Đang tải…' : 'Chưa có số liệu.'}</p>}
          </ChartCard>
          <ChartCard title="Thiết bị cổng" description="Thiết bị bị thu hồi không thể quét nữa." state={devices}>
            {devList ? <DonutRatio value={devActive} total={devList.length} label="Thiết bị đang hoạt động" caption={`${devActive}/${devList.length} đang hoạt động, ${devList.length - devActive} đã thu hồi`} /> : <p className="text-sm text-ink-600">{devices.loading ? 'Đang tải…' : 'Chưa có số liệu.'}</p>}
          </ChartCard>
          <ChartCard title="Authority offline theo trạng thái" description="Kết quả quét offline luôn là tạm thời cho đến khi đồng bộ." state={offline}>
            {offline.loading && !off ? <p className="text-sm text-ink-600" role="status">Đang tải…</p> : off && Object.values(off).every((n) => n !== null) ? <BarChart title="Số designation offline theo trạng thái" data={bars(off, DESIGNATION_SHORT)} unit="designation" height={200} /> : <p className="text-sm text-ink-600">Chưa có số liệu đáng tin cậy.</p>}
          </ChartCard>
          <ChartCard title="Tài khoản" description="Vai trò có thể chồng nhau nên không cộng dồn." state={users}>
            {users.loading && !u ? <p className="text-sm text-ink-600" role="status">Đang tải…</p> : (
              <BarChart title="Số tài khoản theo nhóm" data={[{ label: 'Tổng', value: u?.total ?? 0 }, { label: 'Tổ chức', value: u?.organizers ?? 0 }, { label: 'Quản trị', value: u?.admins ?? 0 }, { label: 'Khóa', value: u?.locked ?? 0 }]} unit="tài khoản" height={200} />
            )}
          </ChartCard>
        </div>
        <Alert tone="info" title="Doanh thu chưa có trên trang này">Máy chủ chưa có API tổng hợp doanh thu toàn hệ thống nên không hiển thị số tiền để tránh trộn dữ liệu thật và thử nghiệm. Doanh thu theo từng sự kiện xem ở trang Báo cáo của sự kiện.</Alert>
      </div>
    </>
  );
}
