import { useState } from 'react';
import { Alert, Badge, Button, DateTime, EmptyState, ErrorState, Input, Modal, Money, Select, Skeleton, Table, useToast } from '../../components/ui';
import { DateTimeField, SectionHeader, SegmentedControl, fromLocalInputValue } from '../../components/ui/extra';
import { api, apiError } from './workspaceApi';
import { useAsync } from './useAsync';
import { useEventWorkspace } from './workspaceContext';
import { vndToCents } from './workspaceUtils';

const FORM_ID = 'coupon-form';

function CreateCouponModal({ event, types, onClose, onCreated }) {
  const [f, setF] = useState({ code: '', type: 'PERCENT', value: '', ticketTypeId: '', maxRedemptions: '', validFrom: '', validUntil: '' });
  const [errors, setErrors] = useState({}); const [server, setServer] = useState(''); const [busy, setBusy] = useState(false);
  const set = (k) => (e) => setF((s) => ({ ...s, [k]: e?.target ? e.target.value : e }));
  async function submit(ev) {
    ev.preventDefault(); setServer('');
    const err = {}; const code = f.code.trim().toUpperCase(); let value;
    if (!/^[A-Z0-9_-]{3,40}$/.test(code)) err.code = 'Mã gồm 3–40 ký tự A–Z, 0–9, _ hoặc -.';
    if (f.type === 'PERCENT') { value = Number(f.value); if (!Number.isInteger(value) || value < 1 || value > 100) err.value = 'Phần trăm là số nguyên từ 1 đến 100.'; }
    else { try { value = vndToCents(f.value); if (value < 1) err.value = 'Số tiền phải lớn hơn 0.'; } catch (e) { err.value = e.message; } }
    if (f.maxRedemptions && (!Number.isInteger(Number(f.maxRedemptions)) || Number(f.maxRedemptions) < 1)) err.maxRedemptions = 'Số lượt tối đa là số nguyên từ 1, hoặc để trống nếu không giới hạn.';
    const validFrom = fromLocalInputValue(f.validFrom), validUntil = fromLocalInputValue(f.validUntil);
    if (validFrom && validUntil && Date.parse(validUntil) <= Date.parse(validFrom)) err.validUntil = 'Giờ hết hạn phải sau giờ bắt đầu.';
    setErrors(err); if (Object.keys(err).length) return;
    const body = { code, type: f.type, value };
    if (f.ticketTypeId) body.ticketTypeId = f.ticketTypeId;
    if (f.maxRedemptions) body.maxRedemptions = Number(f.maxRedemptions);
    if (validFrom) body.validFrom = validFrom;
    if (validUntil) body.validUntil = validUntil;
    setBusy(true);
    try { await api.createCoupon(event.eventId, body); await onCreated(code); } catch (e) { setServer(apiError(e).message); } finally { setBusy(false); }
  }
  return <Modal open onClose={busy ? undefined : onClose} size="lg" title="Tạo coupon"
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Hủy</Button><Button type="submit" form={FORM_ID} loading={busy} loadingLabel="Đang tạo…">Tạo coupon</Button></>}>
    <form id={FORM_ID} onSubmit={submit} noValidate className="space-y-4">
      <Input label="Mã coupon" required maxLength={40} value={f.code} onChange={set('code')} error={errors.code} placeholder="VD: SUMMER20" help="Tự động chuyển thành chữ hoa." />
      <div><p className="mb-1 text-sm font-semibold text-ink-800">Hình thức giảm</p><SegmentedControl label="Hình thức giảm" value={f.type} onChange={(v) => setF((s) => ({ ...s, type: v, value: '' }))} options={[{ value: 'PERCENT', label: 'Phần trăm (%)' }, { value: 'FIXED', label: 'Số tiền (VNĐ)' }]} /></div>
      <Input label={f.type === 'PERCENT' ? 'Giảm (%)' : 'Giảm mỗi vé (VNĐ)'} required inputMode="numeric" value={f.value} onChange={set('value')} error={errors.value} help={f.type === 'PERCENT' ? '1 đến 100.' : 'Số nguyên VNĐ, không dưới 0 sau khi giảm.'} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Select label="Áp dụng cho" value={f.ticketTypeId} onChange={set('ticketTypeId')} placeholder="Mọi loại vé" options={types.map((t) => ({ value: t.ticketTypeId, label: t.name }))} />
        <Input label="Số lượt dùng tối đa" optional inputMode="numeric" value={f.maxRedemptions} onChange={set('maxRedemptions')} error={errors.maxRedemptions} help="Để trống = không giới hạn." />
        <DateTimeField label="Hiệu lực từ" optional value={f.validFrom} onChange={set('validFrom')} showTimezone={false} />
        <DateTimeField label="Hiệu lực đến" optional value={f.validUntil} onChange={set('validUntil')} error={errors.validUntil} />
      </div>
      {server && <Alert tone="danger">{server}</Alert>}
    </form>
  </Modal>;
}

export default function CouponsTab() {
  const { event, can } = useEventWorkspace();
  const toast = useToast();
  const coupons = useAsync((s) => api.coupons(event.eventId, s), [event.eventId]);
  const types = useAsync((s) => api.ticketTypes(event.eventId, s), [event.eventId]);
  const [open, setOpen] = useState(false); const [pending, setPending] = useState(null);
  const typeName = (id) => (id ? types.data?.find((t) => t.ticketTypeId === id)?.name || 'Một loại vé' : 'Mọi loại vé');
  async function toggle(c) {
    setPending(c.couponId);
    try { await api.setCouponActive(event.eventId, c.couponId, !c.active); toast({ tone: 'success', title: c.active ? `Đã tắt ${c.code}` : `Đã bật ${c.code}` }); coupons.reload(); }
    catch (e) { toast({ tone: 'danger', title: apiError(e).message }); } finally { setPending(null); }
  }
  const rows = coupons.data || [];
  const columns = [
    { key: 'code', header: 'Mã', primary: true, render: (c) => <span className="font-mono">{c.code}</span> },
    { key: 'value', header: 'Giảm', render: (c) => (c.type === 'PERCENT' ? `${c.value}%` : <Money cents={c.value} />) },
    { key: 'used', header: 'Đã dùng / tối đa', align: 'right', render: (c) => `${c.redeemedCount ?? 0} / ${c.maxRedemptions ?? 'không giới hạn'}` },
    { key: 'type', header: 'Áp dụng', render: (c) => typeName(c.ticketTypeId) },
    { key: 'valid', header: 'Hiệu lực', render: (c) => (c.validFrom || c.validUntil ? <>{c.validFrom ? <DateTime value={c.validFrom} /> : '…'} – {c.validUntil ? <DateTime value={c.validUntil} /> : '…'}</> : 'Không giới hạn') },
    { key: 'active', header: 'Trạng thái', render: (c) => <Badge tone={c.active ? 'success' : 'neutral'} icon={c.active ? 'check' : 'ban'}>{c.active ? 'Đang bật' : 'Đã tắt'}</Badge> },
    { key: 'act', header: 'Thao tác', align: 'right', render: (c) => <Button size="sm" variant="secondary" loading={pending === c.couponId} loadingLabel="Đang lưu…" onClick={() => toggle(c)} disabled={!can.edit}>{c.active ? 'Tắt' : 'Bật'}</Button> },
  ];
  return (
    <div className="space-y-4">
      <SectionHeader title="Coupon" description="Mã giảm giá do khách nhập khi thanh toán; máy chủ tính lại giá." actions={can.sell && <Button icon="plus" onClick={() => setOpen(true)}>Tạo coupon</Button>} />
      {coupons.loading && !coupons.data && <Skeleton lines={4} label="Đang tải coupon" />}
      {coupons.error && <ErrorState description={coupons.error.message} onRetry={coupons.reload} />}
      {coupons.data && (rows.length === 0
        ? <EmptyState icon="star" title="Chưa có coupon" description="Tạo mã để khuyến mãi cho một loại vé hoặc cả sự kiện." action={can.sell && <Button onClick={() => setOpen(true)}>Tạo coupon</Button>} />
        : <Table caption="Coupon của sự kiện" columns={columns} rows={rows} getRowKey={(c) => c.couponId} />)}
      {open && <CreateCouponModal event={event} types={types.data || []} onClose={() => setOpen(false)} onCreated={async (code) => { setOpen(false); toast({ tone: 'success', title: `Đã tạo coupon ${code}` }); coupons.reload(); }} />}
    </div>
  );
}
