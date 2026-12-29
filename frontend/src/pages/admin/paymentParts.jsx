import { useState } from 'react';
import { Alert, Badge, Button, Drawer, Input, Modal, Select, Skeleton, Textarea } from '../../components/ui';
import { KeyValueList, Timeline } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { errorInfo, paymentsApi } from './api';
import { CASE_STATE, CASE_STATE_TONE, CASE_TYPE, DISPOSITION, DISPOSITION_HELP, ENVIRONMENT, PAY_STATUS, PAY_STATUS_ICON, SEVERITY, label } from './labels';
import { LoadError, Mono, ToneChip } from './common';
import { CASE_REASON_MAX, isSimulated, money, providerText } from './helpers';
import { useRemote } from './hooks';

export const PayStatus = ({ value }) => <ToneChip table={PAY_STATUS_ICON} labels={PAY_STATUS} value={value} />;
export const CaseState = ({ value }) => <ToneChip table={CASE_STATE_TONE} labels={CASE_STATE} value={value} />;

/** Modal with a required/optional free-text reason. `onSubmit(reason)` rejects with an error to show inside. */
export function ReasonDialog({ open, onClose, title, description, intro, consequences = [], reasonLabel = 'Lý do', required = true, max, confirmLabel, tone = 'primary', children, extraValid = true, onSubmit }) {
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const trimmed = reason.trim();
  const problem = required && !trimmed ? 'Cần nhập lý do.' : trimmed.length > max ? `Tối đa ${max} ký tự.` : '';
  const [touched, setTouched] = useState(false);
  const close = () => { if (!busy) { setReason(''); setTouched(false); setError(null); onClose(); } };
  const submit = async (e) => {
    e.preventDefault();
    setTouched(true);
    if (busy || problem || !extraValid) return;
    setBusy(true); setError(null);
    try { await onSubmit(trimmed); setReason(''); setTouched(false); } catch (err) { setError(errorInfo(err)); } finally { setBusy(false); }
  };
  return (
    <Modal open={open} onClose={close} dismissible={!busy} title={title} description={description}
      footer={<><Button variant="secondary" onClick={close} disabled={busy}>Hủy</Button><Button variant={tone === 'danger' ? 'danger' : 'primary'} type="submit" form="reason-form" loading={busy} loadingLabel="Đang xử lý">{confirmLabel}</Button></>}>
      <form id="reason-form" onSubmit={submit} className="grid gap-4" noValidate>
        {intro}
        {consequences.length > 0 && <ul className="grid list-disc gap-1 pl-5 text-sm text-ink-800">{consequences.map((c) => <li key={c}>{c}</li>)}</ul>}
        {children}
        <Textarea label={reasonLabel} required={required} optional={!required} rows={3} value={reason} onChange={(e) => setReason(e.target.value)} onBlur={() => setTouched(true)}
          error={touched ? problem : ''} help={`${trimmed.length}/${max} ký tự. Được lưu để kiểm toán.`} />
        {error && <Alert tone="danger" title="Chưa thực hiện được">{error.message}{error.code ? ` (Mã lỗi: ${error.code})` : ''}</Alert>}
      </form>
    </Modal>
  );
}

export function CaseDrawer({ caseId, onClose, onChanged }) {
  const { data, loading, error, reload } = useRemote((signal) => paymentsApi.caseDetail(caseId, signal), [caseId]);
  const [dialog, setDialog] = useState(null);
  const [action, setAction] = useState('RECORD_ACTION');
  const [evType, setEvType] = useState('');
  const [evRef, setEvRef] = useState('');
  const [notice, setNotice] = useState('');
  const fc = data?.financialCase;
  const needsEvidence = action === 'EXTERNAL_REFUND_RECORDED';
  const done = (message) => { setDialog(null); setNotice(message); reload(); onChanged?.(); };
  const items = (data?.dispositions || []).map((d) => ({
    id: d.dispositionId, at: d.occurredAt, title: label(DISPOSITION, d.action), tone: d.action === 'SYSTEM_OPENED' ? 'neutral' : 'brand', icon: d.action === 'ACKNOWLEDGE' ? 'check' : 'edit',
    description: d.reason, meta: <>{d.actor}{d.actorRole ? ` (${d.actorRole})` : ''}{d.evidenceReference ? ` · Bằng chứng ${d.evidenceType || ''}: ${d.evidenceReference}` : ''}{d.newState ? ` · → ${label(CASE_STATE, d.newState)}` : ''}</>,
  }));
  return (
    <Drawer open onClose={onClose} title="Hồ sơ tài chính" description={fc ? label(CASE_TYPE, fc.caseType) : undefined}
      footer={<Button variant="secondary" onClick={onClose}>Đóng</Button>}>
      {loading && !data ? <Skeleton lines={6} /> : error ? <LoadError error={error} onRetry={reload} title="Không tải được hồ sơ" /> : fc && (
        <div className="grid gap-5">
          {notice && <Alert tone="success">{notice}</Alert>}
          {fc.overdue && <Alert tone="danger" title="Hồ sơ đã quá hạn xử lý">Hãy tiếp nhận hoặc ghi nhận hành động sớm nhất có thể.</Alert>}
          <p className="flex flex-wrap items-center gap-2"><CaseState value={fc.state} /><Badge tone={fc.severity === 'HIGH' ? 'danger' : 'warning'} icon="alert">Mức độ {label(SEVERITY, fc.severity)}</Badge>
            {isSimulated({ providerEnvironment: fc.providerEnvironment }) && <Badge tone="neutral" icon="info">Thanh toán thử nghiệm</Badge>}</p>
          <p className="text-sm text-ink-800">{fc.summary}</p>
          <KeyValueList columns={2} items={[
            { label: 'Mở lúc', value: formatDateTime(fc.openedAt) }, { label: 'Môi trường', value: label(ENVIRONMENT, fc.providerEnvironment) },
            { label: 'Hạn tiếp nhận', value: formatDateTime(fc.ackDueAt) }, { label: 'Hạn xử lý', value: formatDateTime(fc.actionDueAt) },
            { label: 'Tiếp nhận bởi', value: fc.acknowledgedBy ? `${fc.acknowledgedBy} (${formatDateTime(fc.acknowledgedAt)})` : null },
            { label: 'Đóng lúc', value: fc.closedAt ? `${formatDateTime(fc.closedAt)}${fc.closeReason ? ` - ${fc.closeReason}` : ''}` : null, hidden: !fc.closedAt },
            { label: 'Mã thanh toán', value: <Mono>{fc.paymentRequestId}</Mono> },
          ]} />
          {data.payment && <p className="text-sm text-ink-700">Giao dịch: <strong className="tabular-nums">{money(data.payment.amountCents)}</strong> · <PayStatus value={data.payment.status} /> · {providerText(data.payment)}</p>}
          <section aria-labelledby="cd-hist"><h3 id="cd-hist" className="mb-1 text-sm font-bold text-ink-900">Lịch sử xử lý</h3><p className="mb-3 text-xs text-ink-600">Chỉ ghi thêm, không sửa hay xóa.</p>
            <Timeline items={items} empty={<p className="text-sm text-ink-600">Chưa có hành động nào.</p>} dense />
          </section>
          {fc.state !== 'CLOSED' ? (
            <div className="flex flex-wrap gap-2 border-t border-ink-200 pt-4">
              {fc.state === 'OPEN' && <Button variant="secondary" icon="eye" onClick={() => setDialog('ack')}>Tiếp nhận hồ sơ…</Button>}
              <Button icon="edit" onClick={() => setDialog('disp')}>Ghi nhận xử lý…</Button>
            </div>
          ) : <Alert tone="info">Hồ sơ đã đóng; không thể ghi thêm hành động.</Alert>}
        </div>
      )}
      <ReasonDialog open={dialog === 'ack'} onClose={() => setDialog(null)} title="Tiếp nhận hồ sơ" description="Xác nhận bạn đã nhận và sẽ xử lý hồ sơ này." required={false} max={CASE_REASON_MAX} reasonLabel="Ghi chú"
        confirmLabel="Tiếp nhận" consequences={['Hồ sơ chuyển sang "Đã tiếp nhận".', 'Hành động được ghi vào lịch sử và không thể sửa.']}
        onSubmit={async (reason) => { await paymentsApi.acknowledge(caseId, reason); done('Đã tiếp nhận hồ sơ.'); }} />
      <ReasonDialog open={dialog === 'disp'} onClose={() => setDialog(null)} title="Ghi nhận xử lý" description="Mỗi hành động được lưu vĩnh viễn trong lịch sử." max={CASE_REASON_MAX} confirmLabel="Ghi nhận"
        extraValid={!needsEvidence || (evType.trim() && evRef.trim())}
        consequences={['Hệ thống không tự hoàn tiền hay đổi trạng thái giao dịch từ hành động này.']}
        onSubmit={async (reason) => { await paymentsApi.disposition(caseId, { action, reason, evidenceType: needsEvidence ? evType.trim() : '', evidenceReference: needsEvidence ? evRef.trim() : '' }); done('Đã ghi nhận hành động.'); }}>
        <Select label="Hành động" value={action} onChange={(e) => setAction(e.target.value)} help={DISPOSITION_HELP[action]}
          options={Object.keys(DISPOSITION_HELP).map((k) => ({ value: k, label: DISPOSITION[k] }))} />
        {needsEvidence && (
          <div className="grid gap-3 sm:grid-cols-2">
            <Input label="Loại bằng chứng" required maxLength={40} value={evType} onChange={(e) => setEvType(e.target.value)} help="Ví dụ: sao kê, biên nhận" />
            <Input label="Mã tham chiếu" required maxLength={500} value={evRef} onChange={(e) => setEvRef(e.target.value)} />
          </div>
        )}
      </ReasonDialog>
    </Drawer>
  );
}
