import { useState } from 'react';
import { Alert, Badge, Button, Card, CardHeader, DateTime, EmptyState, Select, StatusChip, Table } from '../../components/ui';
import { BarChart, DonutRatio, LineChart, StatCard } from '../../components/ui/extra';
import { OUTCOME_LABELS } from '../../services/admissionHistoryService';
import { opsApi } from './opsApi';
import useLoad from './useLoad';
import { DataState, Unsupported } from './common';
import { dm, hhmm, num, pct } from './fmt';
import { EventGate } from './workspace';

const INTERVALS = [{ value: '0', label: 'Tắt' }, { value: '15000', label: 'Mỗi 15 giây' }, { value: '30000', label: 'Mỗi 30 giây' }, { value: '60000', label: 'Mỗi 60 giây' }];
const BUCKETS = [{ value: '5', label: '5 phút' }, { value: '15', label: '15 phút' }, { value: '30', label: '30 phút' }, { value: '60', label: '1 giờ' }];

export default function LivePage() {
  return <EventGate>{(event) => <Inner event={event} />}</EventGate>;
}

function Inner({ event }) {
  const id = event.eventId;
  const [interval, setIntervalMs] = useState('30000'), [bucket, setBucket] = useState('15');
  const poll = Number(interval);
  const stats = useLoad((s) => opsApi.stats(id, s), [id], { poll });
  const timeline = useLoad((s) => opsApi.timeline(id, Number(bucket), s), [id, bucket], { poll });
  const gate = useLoad((s) => opsApi.gateAnalytics(id, s), [id], { poll });
  const all = [stats, timeline, gate];
  const refreshAll = () => all.forEach((r) => r.reload());
  const lastOk = [stats, timeline].map((r) => r.updatedAt).filter(Boolean).sort((a, b) => b - a)[0];
  const stale = (stats.error && stats.data) || (timeline.error && timeline.data);
  const g = gate.data;
  const s = stats.data;
  const accepted = g?.acceptedEntries ?? s?.acceptedCount;
  const duplicate = g?.duplicateAttempts ?? s?.duplicateCount;
  const rejected = g?.rejectedAttempts ?? (s ? s.deviceRejectedCount + s.invalidCount : undefined);
  const gateUnsupported = gate.error && !gate.data && ['notfound', 'unsupported'].includes(gate.error.kind);

  return (
    <div className="flex flex-col gap-6">
      <h2 className="sr-only">Theo dõi trực tiếp</h2>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <p className="text-sm text-ink-600" data-testid="live-asof">{lastOk ? <>Cập nhật lúc <strong>{hhmm(lastOk)}</strong>. Số liệu làm mới theo chu kỳ, không phải thời gian thực.</> : 'Đang tải số liệu…'}</p>
        <div className="flex flex-wrap items-end gap-3">
          <Select label="Tự làm mới" value={interval} onChange={(e) => setIntervalMs(e.target.value)} options={INTERVALS} wrapperClassName="min-w-40" />
          <Button variant="secondary" icon="refresh" onClick={refreshAll}>Làm mới</Button>
        </div>
      </div>
      <p role="status" aria-live="polite" className="sr-only">{lastOk ? `Đã cập nhật lúc ${hhmm(lastOk)}` : ''}</p>
      {stale && (
        <Alert tone="warning" title={`Không cập nhật được từ ${lastOk ? hhmm(lastOk) : 'lần tải đầu'}`}>
          Số liệu bên dưới là lần tải gần nhất và có thể đã cũ. {(stats.error || timeline.error).message}
        </Alert>
      )}

      <DataState res={stats} skeleton={3}>
        {() => (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <StatCard icon="check" label="Đã vào" value={num(accepted)} hint="Lượt vào được máy chủ chấp nhận" />
            <StatCard icon="alert" label="Quét trùng" value={num(duplicate)} hint="Vé đã dùng hết lượt" />
            <StatCard icon="ban" label="Bị từ chối" value={num(rejected)} hint="Sai chữ ký, sai sự kiện, vé vô hiệu…" />
            {g ? <StatCard icon="users" label="Tỷ lệ có mặt" value={pct(g.attendanceRate)} hint={`${num(g.attendedEligibleTickets)} / ${num(g.eligibleTickets)} vé hợp lệ`} />
              : <StatCard icon="ticket" label="Vé hợp lệ" value={num(s.totalIssued)} hint="Tổng vé đang ISSUED" />}
          </div>
        )}
      </DataState>

      <Card>
        <CardHeader title="Lượt quét theo thời gian" description="Tính theo giờ quét tại cổng (Asia/Ho_Chi_Minh). Khung không có lượt quét được bỏ qua."
          actions={<Select label="Khung" value={bucket} onChange={(e) => setBucket(e.target.value)} options={BUCKETS} wrapperClassName="min-w-32" />} />
        <DataState res={timeline} isEmpty={(d) => !d.length} empty={<EmptyState icon="scan" title="Chưa có lượt quét nào" description="Biểu đồ sẽ xuất hiện khi thiết bị bắt đầu quét vé." />}>
          {(rows) => {
            const multiDay = dm(rows[0].bucketStart) !== dm(rows[rows.length - 1].bucketStart);
            const labels = rows.map((r) => (multiDay ? `${dm(r.bucketStart)} ${hhmm(r.bucketStart)}` : hhmm(r.bucketStart)));
            return <LineChart title="Lượt quét theo khung thời gian" unit="lượt" labels={labels} area={false}
              series={[{ name: 'Cho vào', values: rows.map((r) => r.accepted) }, { name: 'Quét trùng', values: rows.map((r) => r.duplicate) }, { name: 'Từ chối', values: rows.map((r) => r.rejected) }]} />;
          }}
        </DataState>
      </Card>

      <section aria-labelledby="gate-analytics" className="flex flex-col gap-4">
        <h3 id="gate-analytics" className="text-xl font-semibold text-ink-950">Phân tích cổng</h3>
        {gateUnsupported && <Unsupported title="Phân tích cổng" gap="T54 / NEW-ORG-11b">Máy chủ chưa cung cấp phân tích soát vé. Thẻ số liệu ở trên lấy từ thống kê cơ bản.</Unsupported>}
        {!gateUnsupported && <DataState res={gate} skeleton={3}>{(d) => <GateAnalytics g={d} />}</DataState>}
      </section>
    </div>
  );
}

function GateAnalytics({ g }) {
  const outcomes = Object.entries(g.attemptsByOutcome || {}).map(([k, v]) => ({ label: OUTCOME_LABELS[k] || k, value: v }));
  const o = g.offlineSync;
  const devices = [
    { key: 'label', header: 'Thiết bị', primary: true, render: (d) => <span className="font-semibold">{d.label}</span> },
    { key: 'status', header: 'Trạng thái', render: (d) => <StatusChip domain="device" value={d.status} /> },
    { key: 'seen', header: 'Lần cuối', render: (d) => (d.lastSeenAt ? <DateTime value={d.lastSeenAt} /> : 'Chưa từng') },
    { key: 'accepted', header: 'Vào', align: 'right', render: (d) => num(d.accepted) },
    { key: 'off', header: 'Vào khi đồng bộ', align: 'right', render: (d) => num(d.acceptedOffline) },
    { key: 'dup', header: 'Trùng', align: 'right', render: (d) => num(d.duplicate) },
    { key: 'rej', header: 'Từ chối', align: 'right', render: (d) => num(d.rejected) },
  ];
  return (
    <>
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Kết quả quét" description={`${num(g.scanAttempts)} lượt quét; ${num(g.uniqueAcceptedTickets)} vé khác nhau đã vào.`} />
          <BarChart title="Số lượt quét theo kết quả" unit="lượt" data={outcomes} emptyText="Chưa có lượt quét nào." />
        </Card>
        <Card>
          <CardHeader title="Có mặt" />
          <DonutRatio value={g.attendedEligibleTickets ?? 0} total={g.eligibleTickets ?? 0} label="Vé hợp lệ đã vào" caption={`${num(g.attendedEligibleTickets)} / ${num(g.eligibleTickets)} vé`} />
        </Card>
      </div>
      <Card>
        <CardHeader title="Theo thiết bị" />
        <Table caption="Thống kê theo thiết bị" columns={devices} rows={g.devices || []} getRowKey={(d) => d.deviceId}
          empty={<EmptyState icon="device" title="Chưa có thiết bị nào quét" />} />
      </Card>
      <Card>
        <CardHeader title="Đồng bộ ngoại tuyến" description="Kết quả ngoại tuyến là TẠM THỜI cho đến khi máy chủ xác nhận khi đồng bộ." actions={<Badge tone="warning" icon="clock">Tạm thời</Badge>} />
        {o ? (
          <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {[['Quan sát đã đồng bộ', o.observationsSynced], ['Vào tạm thời, chờ xác nhận', o.admissionsProvisionallyAdmitted], ['Đã xác nhận khi đồng bộ', o.confirmedAccepted], ['Xung đột', o.conflicts]].map(([k, v]) => (
              <div key={k}><dt className="text-sm text-ink-600">{k}</dt><dd className="num-display text-2xl font-bold tabular-nums text-ink-950">{num(v)}</dd></div>
            ))}
          </dl>
        ) : <p className="text-sm text-ink-600">Chưa có dữ liệu đồng bộ ngoại tuyến.</p>}
        <p className="mt-3 text-sm text-ink-600">Quan sát ngoại tuyến chưa đồng bộ thì máy chủ chưa biết, nên không có số ước tính{g.deviceBacklogObservable === false ? ' (deviceBacklogObservable = false)' : ''}.</p>
      </Card>
    </>
  );
}
