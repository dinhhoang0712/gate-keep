import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Alert, Badge, Button, Card, EmptyState, Input, PageHeader, Pagination, Select, Table, Tabs } from '../../components/ui';
import { FilterBar } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { errorText, paymentsApi } from './api';
import { CASE_STATE, CASE_TYPE, ENVIRONMENT, PAY_STATUS, PROVIDER, REFUND_STATE, RECONCILIATION, SEVERITY, label } from './labels';
import { ListSkeleton, LoadError, Mono } from './common';
import { useRemote, useUrlFilters } from './hooks';
import { UUID_RE, money, isSimulated } from './helpers';
import { CaseDrawer, CaseState, PayStatus } from './paymentParts';

const SIZE = 10;
const opts = (map) => Object.entries(map).map(([value, l]) => ({ value, label: l }));

function Lookup() {
  const navigate = useNavigate();
  const [kind, setKind] = useState('reservation');
  const [value, setValue] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const submit = async (e) => {
    e.preventDefault();
    const v = value.trim();
    if (!UUID_RE.test(v)) { setError('Nhập mã đúng định dạng UUID (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx).'); return; }
    setBusy(true); setError('');
    try {
      const p = kind === 'reservation' ? await paymentsApi.byReservation(v) : await paymentsApi.get(v);
      navigate(`/admin/payments/${p.paymentRequestId}`);
    } catch (err) { setError(errorText(err)); setBusy(false); }
  };
  return (
    <Card>
      <form onSubmit={submit} noValidate className="grid items-start gap-3 md:grid-cols-[12rem_minmax(0,1fr)_auto]">
        <Select label="Tra cứu theo" value={kind} onChange={(e) => { setKind(e.target.value); setError(''); }} options={[{ value: 'reservation', label: 'Mã đặt chỗ' }, { value: 'payment', label: 'Mã thanh toán' }]} />
        <Input label={kind === 'reservation' ? 'Mã đặt chỗ (UUID)' : 'Mã thanh toán (UUID)'} value={value} onChange={(e) => { setValue(e.target.value); setError(''); }} error={error} autoComplete="off" spellCheck={false} placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx" />
        <Button type="submit" icon="search" loading={busy} loadingLabel="Đang tra" className="md:mt-7">Tra cứu</Button>
      </form>
    </Card>
  );
}

function PaymentsTab() {
  const { values, page, set, reset, active } = useUrlFilters({ q: '', status: '', provider: '', environment: '', refundState: '', reconciliationState: '' });
  const { data, loading, error, reload } = useRemote((signal) => paymentsApi.list({ ...values, q: values.q.trim(), page: page - 1, size: SIZE }, signal), [values.q, values.status, values.provider, values.environment, values.refundState, values.reconciliationState, page]);
  const items = data?.items || [];
  const total = data?.total ?? 0;
  const columns = [
    { key: 'id', header: 'Giao dịch', primary: true, render: (p) => <Link to={`/admin/payments/${p.paymentRequestId}`} className="font-semibold text-brand-700 underline-offset-2 hover:underline"><Mono>{p.paymentRequestId.slice(0, 8)}…</Mono><span className="block text-xs font-normal text-ink-600">{formatDateTime(p.createdAt)}</span></Link> },
    { key: 'amount', header: 'Số tiền', align: 'right', render: (p) => <span className="font-semibold">{money(p.amountCents)}</span> },
    { key: 'status', header: 'Trạng thái', render: (p) => <PayStatus value={p.status} /> },
    { key: 'provider', header: 'Hình thức', render: (p) => (isSimulated(p) ? <Badge tone="neutral" icon="info">{label(PROVIDER, p.provider)}</Badge> : label(PROVIDER, p.provider)) },
    { key: 'refund', header: 'Hoàn tiền', render: (p) => label(REFUND_STATE, p.refundState || 'NONE') },
    { key: 'recon', header: 'Đối soát', render: (p) => label(RECONCILIATION, p.reconciliationState) },
  ];
  return (
    <div className="grid gap-4">
      <FilterBar search={values.q} onSearch={(q) => set({ q })} placeholder="Tìm theo mã giao dịch, mã đặt chỗ hoặc mã tham chiếu" searchLabel="Tìm giao dịch" onReset={active ? reset : undefined} summary={loading ? 'Đang tải…' : `${total} giao dịch${active ? ' phù hợp bộ lọc' : ''}`}>
        <Select label="Trạng thái" wrapperClassName="min-w-32 basis-32 flex-1" value={values.status} onChange={(e) => set({ status: e.target.value })} placeholder="Tất cả" options={opts(PAY_STATUS)} />
        <Select label="Hình thức" wrapperClassName="min-w-32 basis-32 flex-1" value={values.provider} onChange={(e) => set({ provider: e.target.value })} placeholder="Tất cả" options={opts(PROVIDER)} />
        <Select label="Môi trường" wrapperClassName="min-w-32 basis-32 flex-1" value={values.environment} onChange={(e) => set({ environment: e.target.value })} placeholder="Tất cả" options={opts(ENVIRONMENT)} />
        <Select label="Hoàn tiền" wrapperClassName="min-w-32 basis-32 flex-1" value={values.refundState} onChange={(e) => set({ refundState: e.target.value })} placeholder="Tất cả" options={opts(REFUND_STATE)} />
        <Select label="Đối soát" wrapperClassName="min-w-32 basis-32 flex-1" value={values.reconciliationState} onChange={(e) => set({ reconciliationState: e.target.value })} placeholder="Tất cả" options={opts(RECONCILIATION)} />
      </FilterBar>
      {loading && !data ? <ListSkeleton /> : error ? <LoadError error={error} onRetry={reload} /> : (
        <>
          <Table caption="Danh sách giao dịch" columns={columns} rows={items} getRowKey={(p) => p.paymentRequestId} busy={loading}
            empty={<EmptyState icon="wallet" title={active ? 'Không có giao dịch phù hợp' : 'Chưa có giao dịch'} description={active ? 'Thử bỏ bớt bộ lọc.' : undefined} />} />
          {total > SIZE && <Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => set({ page: p })} />}
        </>
      )}
    </div>
  );
}

function CasesTab() {
  const { values, page, set, reset, active } = useUrlFilters({ state: '', type: '', severity: '', overdue: '' });
  const [open, setOpen] = useState(null);
  const { data, loading, error, reload } = useRemote((signal) => paymentsApi.cases({ state: values.state, type: values.type, severity: values.severity, overdue: values.overdue === '1', page: page - 1, size: SIZE }, signal), [values.state, values.type, values.severity, values.overdue, page]);
  const items = data?.items || [];
  const total = data?.total ?? 0;
  const columns = [
    { key: 'type', header: 'Loại hồ sơ', primary: true, render: (c) => <button type="button" onClick={() => setOpen(c.caseId)} className="text-left font-semibold text-brand-700 underline-offset-2 hover:underline">{label(CASE_TYPE, c.caseType)}<span className="block text-xs font-normal text-ink-600">Mở lúc {formatDateTime(c.openedAt)}</span></button> },
    { key: 'state', header: 'Trạng thái', render: (c) => <span className="flex flex-wrap gap-1.5"><CaseState value={c.state} />{c.overdue && <Badge tone="danger" icon="clock">Quá hạn</Badge>}</span> },
    { key: 'severity', header: 'Mức độ', render: (c) => <Badge tone={c.severity === 'HIGH' ? 'danger' : 'warning'} icon="alert">{label(SEVERITY, c.severity)}</Badge> },
    { key: 'due', header: 'Hạn xử lý', render: (c) => formatDateTime(c.actionDueAt) || '–' },
    { key: 'pay', header: 'Giao dịch', render: (c) => <Link to={`/admin/payments/${c.paymentRequestId}`} className="text-brand-700 underline-offset-2 hover:underline"><Mono>{c.paymentRequestId.slice(0, 8)}…</Mono></Link> },
  ];
  return (
    <div className="grid gap-4">
      <div className="flex flex-wrap items-end gap-3 rounded-xl border border-ink-200 bg-surface p-3">
        <Select label="Trạng thái" wrapperClassName="min-w-32 basis-32 flex-1" value={values.state} onChange={(e) => set({ state: e.target.value })} placeholder="Tất cả" options={opts(CASE_STATE)} />
        <Select label="Loại hồ sơ" wrapperClassName="min-w-0 basis-full flex-1 sm:basis-56" value={values.type} onChange={(e) => set({ type: e.target.value })} placeholder="Tất cả" options={opts(CASE_TYPE)} />
        <Select label="Mức độ" wrapperClassName="min-w-36" value={values.severity} onChange={(e) => set({ severity: e.target.value })} placeholder="Tất cả" options={opts(SEVERITY)} />
        <label className="flex min-h-11 items-center gap-2 text-sm font-medium text-ink-800"><input type="checkbox" className="size-5 accent-brand-600" checked={values.overdue === '1'} onChange={(e) => set({ overdue: e.target.checked ? '1' : '' })} />Chỉ hồ sơ quá hạn</label>
        {active > 0 && <Button variant="ghost" onClick={reset}>Xóa bộ lọc</Button>}
        <p role="status" className="ml-auto text-sm text-ink-600">{loading ? 'Đang tải…' : `${total} hồ sơ`}</p>
      </div>
      {loading && !data ? <ListSkeleton /> : error ? <LoadError error={error} onRetry={reload} /> : (
        <>
          <Table caption="Hồ sơ tài chính" columns={columns} rows={items} getRowKey={(c) => c.caseId} busy={loading}
            empty={<EmptyState icon="check" title={active ? 'Không có hồ sơ phù hợp' : 'Không có hồ sơ tài chính nào'} description={active ? undefined : 'Hồ sơ được hệ thống mở khi giao dịch cần con người xem xét.'} />} />
          {total > SIZE && <Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => set({ page: p })} />}
        </>
      )}
      {open && <CaseDrawer caseId={open} onClose={() => setOpen(null)} onChanged={reload} />}
    </div>
  );
}

export default function AdminPayments() {
  const { values, set } = useUrlFilters({ tab: 'payments' });
  const tab = values.tab === 'cases' ? 'cases' : 'payments';
  // Switching tabs resets the filters of the other tab (they use different parameter names).
  const change = (t) => { set({ tab: t === 'payments' ? '' : t, q: '', status: '', provider: '', environment: '', refundState: '', reconciliationState: '', state: '', type: '', severity: '', overdue: '', page: '' }); };
  return (
    <>
      <PageHeader title="Thanh toán" description="Tra cứu giao dịch, hoàn tiền và xử lý hồ sơ tài chính. Giao dịch thử nghiệm không có tiền thật." breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Thanh toán' }]} />
      <div className="grid gap-5">
        <Lookup />
        <Alert tone="info" title="Thanh toán thử nghiệm">Hệ thống hiện chỉ dùng thanh toán thử nghiệm và miễn phí. Giao dịch VNPay là dữ liệu lịch sử; số tiền thử nghiệm không tính vào doanh thu thật.</Alert>
        <Tabs label="Mục thanh toán" value={tab} onChange={change} tabs={[
          { id: 'payments', label: 'Giao dịch', panel: <PaymentsTab /> },
          { id: 'cases', label: 'Hồ sơ tài chính', panel: <CasesTab /> },
        ]} />
      </div>
    </>
  );
}
