import { useState } from 'react';
import { Alert, Button, DateTime, EmptyState, ErrorState, Input, Modal, Money, Skeleton, Table } from '../../components/ui';
import { DateTimeField, SectionHeader, fromLocalInputValue, toLocalInputValue } from '../../components/ui/extra';
import { api, apiError } from './workspaceApi';
import { useAsync } from './useAsync';
import { useEventWorkspace } from './workspaceContext';
import { planQuotaChange, vndToCents } from './workspaceUtils';

const FORM_ID = 'ticket-type-form';
const num = new Intl.NumberFormat('vi-VN');

function CreateTypeModal({ event, open, onClose, onCreated }) {
  const [f, setF] = useState(() => ({ name: '', price: '', quota: '', maxEntries: '1', bundleSize: '1', validFrom: toLocalInputValue(event.startsAt), validUntil: toLocalInputValue(event.endsAt) }));
  const [errors, setErrors] = useState({}); const [server, setServer] = useState(''); const [busy, setBusy] = useState(false);
  const set = (k) => (e) => setF((s) => ({ ...s, [k]: e?.target ? e.target.value : e }));
  async function submit(ev) {
    ev.preventDefault(); setServer('');
    const err = {}; let priceCents = 0;
    if (!f.name.trim()) err.name = 'Nhập tên loại vé.';
    try { priceCents = vndToCents(f.price); } catch (e) { err.price = e.message; }
    const quota = Number(f.quota), maxEntries = Number(f.maxEntries), bundleSize = Number(f.bundleSize);
    if (!Number.isInteger(quota) || quota < 1) err.quota = 'Tổng số vé là số nguyên từ 1.';
    if (!Number.isInteger(maxEntries) || maxEntries < 1) err.maxEntries = 'Tối thiểu 1 lượt vào.';
    if (!Number.isInteger(bundleSize) || bundleSize < 1) err.bundleSize = 'Tối thiểu 1 vé mỗi gói.';
    else if (quota && bundleSize > quota) err.bundleSize = 'Số vé mỗi gói không được lớn hơn tổng số vé.';
    const validFrom = fromLocalInputValue(f.validFrom), validUntil = fromLocalInputValue(f.validUntil);
    if (!validFrom || !validUntil || Date.parse(validUntil) <= Date.parse(validFrom)) err.validUntil = 'Khung giờ vào cổng: giờ kết thúc phải sau giờ bắt đầu.';
    setErrors(err); if (Object.keys(err).length) return;
    setBusy(true);
    try { await api.createTicketType(event.eventId, { name: f.name.trim(), priceCents, quota, maxEntries, bundleSize, validFrom, validUntil }); await onCreated(); }
    catch (e) { setServer(apiError(e).message); } finally { setBusy(false); }
  }
  return <Modal open={open} onClose={busy ? undefined : onClose} size="lg" title="Tạo loại vé" description="Giá và thông tin loại vé chưa thể sửa hoặc xóa sau khi tạo (W-GAP-04); riêng tổng số vé có thể tăng thêm sau này. Hãy kiểm tra kỹ trước khi lưu."
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Hủy</Button><Button type="submit" form={FORM_ID} loading={busy} loadingLabel="Đang tạo…">Tạo loại vé</Button></>}>
    <form id={FORM_ID} onSubmit={submit} noValidate className="space-y-4">
      <Input label="Tên loại vé" required maxLength={120} value={f.name} onChange={set('name')} error={errors.name} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Input label="Giá (VNĐ mỗi đơn vị)" required inputMode="numeric" value={f.price} onChange={set('price')} error={errors.price} help="Nhập 0 cho vé miễn phí. Chỉ số nguyên." />
        <Input label="Tổng số vé (quota)" required inputMode="numeric" value={f.quota} onChange={set('quota')} error={errors.quota} />
        <Input label="Số lượt vào cổng mỗi vé" required inputMode="numeric" value={f.maxEntries} onChange={set('maxEntries')} error={errors.maxEntries} help="1 = chỉ vào một lần." />
        <Input label="Số vé mỗi gói" required inputMode="numeric" value={f.bundleSize} onChange={set('bundleSize')} error={errors.bundleSize} help="Gói 4 = mua 1 đơn vị nhận 4 vé." />
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <DateTimeField label="Vào cổng từ" required value={f.validFrom} onChange={set('validFrom')} showTimezone={false} />
        <DateTimeField label="Vào cổng đến" required value={f.validUntil} onChange={set('validUntil')} error={errors.validUntil} />
      </div>
      {server && <Alert tone="danger">{server}</Alert>}
    </form>
  </Modal>;
}

function QuotaModal({ event, type, onClose, onSaved }) {
  const [mode, setMode] = useState('add'); const [value, setValue] = useState(''); const [reason, setReason] = useState('');
  const [server, setServer] = useState(''); const [busy, setBusy] = useState(false);
  const plan = planQuotaChange(type, mode, value);
  const touched = value.trim() !== '';
  async function submit(ev) {
    ev.preventDefault(); setServer('');
    if (plan.error) return;
    setBusy(true);
    try { await api.adjustTicketTypeQuota(event.eventId, type.ticketTypeId, { quota: plan.quota, expectedQuota: type.quota, reason: reason.trim() || undefined }); await onSaved(); }
    catch (e) { setServer(apiError(e).message); } finally { setBusy(false); }
  }
  const held = type.quota - type.remaining - type.issuedCount;
  return <Modal open onClose={busy ? undefined : onClose} size="md" title={`Thêm slot: ${type.name}`} description="Tăng số vé có thể bán. Người đang chờ trong danh sách chờ sẽ được hệ thống mời tự động (khoảng 30 giây một lần) theo thứ tự đăng ký."
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Hủy</Button><Button type="submit" form="quota-form" loading={busy} loadingLabel="Đang lưu…" disabled={!touched || !!plan.error}>Lưu</Button></>}>
    <form id="quota-form" onSubmit={submit} noValidate className="space-y-4">
      <dl className="grid grid-cols-2 gap-2 rounded-lg bg-ink-50 p-3 text-sm sm:grid-cols-4">
        <div><dt className="text-ink-600">Tổng hiện tại</dt><dd className="font-semibold">{num.format(type.quota)}</dd></div>
        <div><dt className="text-ink-600">Đã phát hành</dt><dd className="font-semibold">{num.format(type.issuedCount)}</dd></div>
        <div><dt className="text-ink-600">Đang giữ chỗ</dt><dd className="font-semibold">{num.format(Math.max(0, held))}</dd></div>
        <div><dt className="text-ink-600">Còn lại</dt><dd className="font-semibold">{num.format(type.remaining)}</dd></div>
      </dl>
      <div className="flex gap-2" role="group" aria-label="Cách thay đổi">
        <Button type="button" size="sm" variant={mode === 'add' ? 'primary' : 'secondary'} onClick={() => { setMode('add'); setValue(''); }}>Thêm slot</Button>
        <Button type="button" size="sm" variant={mode === 'set' ? 'primary' : 'secondary'} onClick={() => { setMode('set'); setValue(''); }}>Đặt lại tổng số vé</Button>
      </div>
      <Input label={mode === 'add' ? 'Thêm bao nhiêu slot' : 'Tổng số vé mới'} required inputMode="numeric" value={value} onChange={(e) => setValue(e.target.value)} error={touched ? plan.error : ''}
        help={touched && !plan.error ? `Tổng mới: ${num.format(plan.quota)} (còn lại ${num.format(type.remaining + plan.quota - type.quota)})` : (mode === 'set' ? `Không thể thấp hơn ${num.format(type.quota - type.remaining)} (vé đã phát hành hoặc đang giữ chỗ).` : undefined)} />
      <Input label="Lý do (không bắt buộc)" maxLength={250} value={reason} onChange={(e) => setReason(e.target.value)} />
      {server && <Alert tone="danger">{server}</Alert>}
    </form>
  </Modal>;
}

export default function TicketTypesTab() {
  const { event, can, reload } = useEventWorkspace();
  const types = useAsync((s) => api.ticketTypes(event.eventId, s), [event.eventId]);
  const [open, setOpen] = useState(false);
  const [quotaFor, setQuotaFor] = useState(null);
  const rows = types.data || [];
  const columns = [
    { key: 'name', header: 'Loại vé', primary: true, render: (t) => t.name },
    { key: 'price', header: 'Giá', align: 'right', render: (t) => <Money cents={t.priceCents} free /> },
    { key: 'quota', header: 'Đã phát hành / tổng', align: 'right', render: (t) => `${num.format(t.issuedCount)} / ${num.format(t.quota)}` },
    { key: 'remaining', header: 'Còn lại', align: 'right', render: (t) => num.format(t.remaining) },
    { key: 'entries', header: 'Lượt vào', align: 'right', render: (t) => t.maxEntries },
    { key: 'bundle', header: 'Vé mỗi gói', align: 'right', render: (t) => t.bundleSize },
    { key: 'valid', header: 'Hiệu lực vào cổng', render: (t) => <><DateTime value={t.validFrom} /> – <DateTime value={t.validUntil} /></> },
    ...(can.sell ? [{ key: 'actions', header: '', align: 'right', render: (t) => <Button size="sm" variant="secondary" icon="plus" onClick={() => setQuotaFor(t)}>Thêm slot</Button> }] : []),
  ];
  return (
    <div className="space-y-4">
      <SectionHeader title="Loại vé" description="Giá hiển thị theo đơn vị bán. Vé gói phát hành nhiều vé cho mỗi đơn vị." actions={can.sell && <Button icon="plus" onClick={() => setOpen(true)}>Tạo loại vé</Button>} />
      {event.status === 'DRAFT' && rows.length === 0 && !types.loading && <Alert tone="info" title="Bước tiếp theo">Thêm ít nhất một loại vé trước khi xuất bản sự kiện.</Alert>}
      {types.loading && !types.data && <Skeleton lines={4} label="Đang tải loại vé" />}
      {types.error && <ErrorState description={types.error.message} onRetry={types.reload} />}
      {types.data && (rows.length === 0
        ? <EmptyState icon="ticket" title="Chưa có loại vé" description={can.sell ? 'Tạo loại vé đầu tiên để bắt đầu mở bán.' : 'Sự kiện này không còn nhận thêm loại vé.'} action={can.sell && <Button onClick={() => setOpen(true)}>Tạo loại vé</Button>} />
        : <Table caption="Loại vé của sự kiện" columns={columns} rows={rows} getRowKey={(t) => t.ticketTypeId} />)}
      <p className="text-sm text-ink-600">Có thể thêm slot (hoặc điều chỉnh tổng số vé) cho loại vé đã tạo. Sửa giá hoặc xóa loại vé chưa được hỗ trợ (W-GAP-04).</p>
      {quotaFor && <QuotaModal event={event} type={quotaFor} onClose={() => setQuotaFor(null)} onSaved={async () => { setQuotaFor(null); types.reload(); reload(); }} />}
      {open && <CreateTypeModal event={event} open onClose={() => setOpen(false)} onCreated={async () => { setOpen(false); types.reload(); reload(); }} />}
    </div>
  );
}
