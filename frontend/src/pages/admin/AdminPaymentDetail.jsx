import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, PageHeader, Skeleton, Table, Tabs } from '../../components/ui';
import { CopyField, KeyValueList } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { paymentsApi } from './api';
import { CASE_TYPE, ENVIRONMENT, REFUND_STATE, RECONCILIATION, label } from './labels';
import { LoadError, Mono } from './common';
import { useRemote } from './hooks';
import { money, REFUND_REASON_MAX, isSimulated, providerText } from './helpers';
import { CaseDrawer, CaseState, PayStatus, ReasonDialog } from './paymentParts';

const IN_FLIGHT = ['CLAIMED', 'SUBMITTING', 'UNCONFIRMED'];

function ProviderEvents({ paymentId }) {
  const { data, loading, error, reload } = useRemote((signal) => paymentsApi.providerEvents(paymentId, signal), [paymentId]);
  if (loading && !data) return <Skeleton lines={4} />;
  if (error) return <LoadError error={error} onRetry={reload} title="Không tải được sự kiện nhà cung cấp" />;
  const columns = [
    { key: 'at', header: 'Thời điểm', primary: true, render: (e) => formatDateTime(e.occurredAt) },
    { key: 'dir', header: 'Hướng', render: (e) => e.direction },
    { key: 'cls', header: 'Phân loại', render: (e) => e.classification },
    { key: 'code', header: 'Mã phản hồi', render: (e) => [e.responseCode, e.transactionStatus].filter(Boolean).join(' / ') || '–' },
    { key: 'amt', header: 'Số tiền', align: 'right', render: (e) => (e.amountCents == null ? '–' : money(e.amountCents)) },
    { key: 'sig', header: 'Chữ ký', render: (e) => (e.signatureVerified ? <Badge tone="success" icon="check">Hợp lệ</Badge> : <Badge tone="warning" icon="alert">Không xác minh</Badge>) },
  ];
  return <Table caption="Sự kiện từ nhà cung cấp thanh toán" columns={columns} rows={data || []} getRowKey={(e) => e.eventId}
    empty={<EmptyState icon="info" title="Chưa có sự kiện nhà cung cấp" description="Giao dịch thử nghiệm và miễn phí không phát sinh sự kiện từ nhà cung cấp." />} />;
}

function PaymentCases({ paymentId, onOpen, version }) {
  const { data, loading, error, reload } = useRemote((signal) => paymentsApi.casesOf(paymentId, signal), [paymentId, version]);
  if (loading && !data) return <Skeleton lines={3} />;
  if (error) return <LoadError error={error} onRetry={reload} title="Không tải được hồ sơ tài chính" />;
  const columns = [
    { key: 'type', header: 'Loại hồ sơ', primary: true, render: (c) => <button type="button" onClick={() => onOpen(c.caseId)} className="text-left font-semibold text-brand-700 underline-offset-2 hover:underline">{label(CASE_TYPE, c.caseType)}</button> },
    { key: 'state', header: 'Trạng thái', render: (c) => <CaseState value={c.state} /> },
    { key: 'opened', header: 'Mở lúc', render: (c) => formatDateTime(c.openedAt) },
  ];
  return <Table caption="Hồ sơ tài chính của giao dịch" columns={columns} rows={data || []} getRowKey={(c) => c.caseId} empty={<EmptyState icon="check" title="Không có hồ sơ tài chính" />} />;
}

export default function AdminPaymentDetail() {
  const { paymentId } = useParams();
  const [tab, setTab] = useState('overview');
  const [version, setVersion] = useState(0);
  const { data: p, loading, error, reload } = useRemote((signal) => paymentsApi.get(paymentId, signal), [paymentId, version]);
  const [dialog, setDialog] = useState(false);
  const [openCase, setOpenCase] = useState(null);
  const [notice, setNotice] = useState(null);
  const refresh = () => setVersion((v) => v + 1);
  const canRefund = p && p.provider === 'VNPAY' && p.status === 'COMPLETED' && p.amountCents > 0 && !IN_FLIGHT.includes(p.refundState);

  const refund = async (reason) => {
    const r = await paymentsApi.refund(paymentId, reason);
    const inFlight = IN_FLIGHT.includes(r?.refundState);
    if (!r || r.paymentRequestId !== paymentId || (r.status !== 'REFUNDED' && !inFlight)) throw new Error('Máy chủ chưa xác nhận kết quả hoàn tiền. Hãy tải lại trang để kiểm tra trạng thái trước khi thử lại.');
    setDialog(false);
    setNotice(r.status === 'REFUNDED' ? ['success', 'Hoàn tiền thành công. Trạng thái vé liên quan sẽ cập nhật sau ít giây.'] : ['info', 'Yêu cầu hoàn tiền đã được tiếp nhận và đang chờ nhà cung cấp xác nhận. Đừng gửi lại; hãy tải lại trang sau ít phút.']);
    refresh();
  };

  const overview = p && (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
      <Card>
        <CardHeader title="Thông tin giao dịch" />
        <KeyValueList columns={2} items={[
          { label: 'Trạng thái', value: <PayStatus value={p.status} /> },
          { label: 'Hình thức', value: isSimulated(p) ? <Badge tone="neutral" icon="info">{providerText(p)}</Badge> : providerText(p) },
          { label: 'Môi trường', value: label(ENVIRONMENT, p.providerEnvironment) },
          { label: 'Tạo lúc', value: formatDateTime(p.createdAt) },
          { label: 'Hoàn tất lúc', value: formatDateTime(p.completedAt) },
          { label: 'Mã tham chiếu', value: p.txnRef, mono: true },
          { label: 'Mã giao dịch nhà cung cấp', value: p.providerTxnNo, mono: true },
          { label: 'Lý do thất bại', value: p.failureReason, hidden: !p.failureReason },
          { label: 'Chi tiết trạng thái', value: p.statusDetail, hidden: !p.statusDetail },
        ]} />
        <div className="mt-5 grid gap-3">
          <CopyField label="Mã thanh toán" value={p.paymentRequestId} />
          <CopyField label="Mã đặt chỗ" value={p.reservationId} />
        </div>
      </Card>
      <div className="grid content-start gap-6">
        <Card>
          <CardHeader title="Đối soát" />
          <KeyValueList items={[
            { label: 'Trạng thái đối soát', value: label(RECONCILIATION, p.reconciliationState) },
            { label: 'Số lần tra cứu', value: p.queryAttempts }, { label: 'Tra cứu gần nhất', value: formatDateTime(p.lastQueryAt) },
            { label: 'Kết quả gần nhất', value: p.lastQueryOutcome }, { label: 'Tra cứu kế tiếp', value: formatDateTime(p.nextQueryAt) },
            { label: 'Chưa xác định từ', value: formatDateTime(p.unresolvedSince), hidden: !p.unresolvedSince },
          ]} />
        </Card>
        <Card>
          <CardHeader title="Hoàn tiền" />
          <KeyValueList items={[
            { label: 'Trạng thái', value: label(REFUND_STATE, p.refundState || 'NONE') }, { label: 'Hình thức', value: p.refundKind, hidden: !p.refundKind },
            { label: 'Lý do', value: p.refundReason, hidden: !p.refundReason }, { label: 'Yêu cầu bởi', value: p.refundRequestedBy, hidden: !p.refundRequestedBy },
            { label: 'Yêu cầu lúc', value: formatDateTime(p.refundRequestedAt), hidden: !p.refundRequestedAt }, { label: 'Hoàn lúc', value: formatDateTime(p.refundedAt), hidden: !p.refundedAt },
          ]} />
          {!canRefund && <p className="mt-3 text-sm text-ink-600">{isSimulated(p) ? 'Giao dịch thử nghiệm/miễn phí không có tiền thật nên không có thao tác hoàn tiền.' : p.status === 'REFUNDED' ? 'Giao dịch đã được hoàn tiền.' : IN_FLIGHT.includes(p.refundState) ? 'Yêu cầu hoàn tiền đang xử lý. Chờ xác nhận, không gửi lại.' : 'Chỉ giao dịch VNPay đã thanh toán thành công và có số tiền lớn hơn 0 mới hoàn tiền được.'}</p>}
          {canRefund && <Button className="mt-4" variant="danger" icon="undo" onClick={() => setDialog(true)}>Hoàn tiền toàn bộ…</Button>}
        </Card>
      </div>
    </div>
  );

  return (
    <>
      <PageHeader title={p ? money(p.amountCents) : 'Giao dịch'} description={p ? `${providerText(p)} · tạo lúc ${formatDateTime(p.createdAt)}` : undefined}
        breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Thanh toán', to: '/admin/payments' }, { label: 'Chi tiết giao dịch' }]} status={p && <PayStatus value={p.status} />}
        actions={p && <Link to={`/admin/payments?tab=cases`} className="inline-flex min-h-11 items-center rounded-md border-[1.5px] border-ink-300 bg-surface px-4 text-sm font-semibold text-ink-900 hover:bg-ink-50">Hàng đợi hồ sơ</Link>} />
      {notice && <Alert tone={notice[0]} className="mb-4">{notice[1]}</Alert>}
      {loading && !p ? <Skeleton lines={8} /> : error ? <LoadError error={error} onRetry={reload} title="Không tải được giao dịch" /> : p && (
        <Tabs label="Chi tiết giao dịch" value={tab} onChange={setTab} tabs={[
          { id: 'overview', label: 'Tổng quan', panel: overview },
          { id: 'provider', label: 'Sự kiện nhà cung cấp', panel: <ProviderEvents paymentId={paymentId} /> },
          { id: 'cases', label: 'Hồ sơ tài chính', panel: <PaymentCases paymentId={paymentId} onOpen={setOpenCase} version={version} /> },
        ]} />
      )}
      {p && (
        <ReasonDialog open={dialog} onClose={() => setDialog(false)} title="Hoàn tiền toàn bộ giao dịch?" tone="danger" confirmLabel="Xác nhận hoàn tiền" max={REFUND_REASON_MAX} reasonLabel="Lý do hoàn tiền"
          description={`${money(p.amountCents)} · ${providerText(p)}`}
          consequences={['Hoàn toàn bộ số tiền, không thể hoàn tác.', 'Vé đã phát hành của đơn này chuyển sang "Đã hoàn tiền".', 'Nếu mạng lỗi giữa chừng, hãy tải lại trang trước khi thử lần nữa.']}
          intro={<p className="text-sm text-ink-700">Mã thanh toán: <Mono>{p.paymentRequestId}</Mono></p>} onSubmit={refund} />
      )}
      {openCase && <CaseDrawer caseId={openCase} onClose={() => setOpenCase(null)} onChanged={refresh} />}
    </>
  );
}
