import { useState } from 'react';
import { Alert, Badge, Button, Card, CardHeader, DateTime, EmptyState, Input, Modal, StatusChip, Table, useToast } from '../../components/ui';
import { Checkbox } from '../../components/ui';
import { ConfirmDialog, CopyField } from '../../components/ui/extra';
import { useOnlineStatus } from '../../hooks';
import { classify, opsApi } from './opsApi';
import useLoad from './useLoad';
import { DataState, StaleBanner } from './common';
import { EventGate } from './workspace';
import OfflineInfo from './OfflineInfo';

export default function DevicesPage() {
  return <EventGate>{(event) => <Inner event={event} />}</EventGate>;
}

function CreateDevice({ eventId, open, onClose, onCreated }) {
  const [label, setLabel] = useState(''), [busy, setBusy] = useState(false), [error, setError] = useState('');
  const trimmed = label.trim();
  const fieldError = trimmed.length > 255 ? 'Tên thiết bị tối đa 255 ký tự.' : '';
  const close = () => { if (!busy) { setLabel(''); setError(''); onClose(); } };
  const submit = async (e) => {
    e.preventDefault();
    if (!trimmed || fieldError || busy) return;
    setBusy(true); setError('');
    try { const created = await opsApi.createDevice(eventId, trimmed); setLabel(''); onCreated(created); }
    catch (err) { setError(classify(err).message); }
    finally { setBusy(false); }
  };
  return (
    <Modal open={open} onClose={close} dismissible={!busy} size="sm" title="Cấp thiết bị soát vé" description="Thiết bị chỉ soát được vé của sự kiện này."
      footer={<><Button variant="secondary" onClick={close} disabled={busy}>Hủy</Button><Button type="submit" form="create-device-form" loading={busy} loadingLabel="Đang cấp…" disabled={!trimmed || Boolean(fieldError)}>Cấp thiết bị</Button></>}>
      <form id="create-device-form" onSubmit={submit} className="grid gap-4">
        <Input label="Tên thiết bị" required maxLength={300} value={label} onChange={(e) => setLabel(e.target.value)} error={fieldError} help="Ví dụ: Cổng A, Quầy VIP. Tối đa 255 ký tự." data-autofocus autoComplete="off" />
        {error && <Alert tone="danger" title="Không cấp được thiết bị">{error}</Alert>}
      </form>
    </Modal>
  );
}

/** MOD-08: the key exists only in this component's state and is dropped when the dialog closes. */
function KeyOnce({ created, onClose }) {
  const [saved, setSaved] = useState(false);
  return (
    <Modal open onClose={() => {}} dismissible={false} size="sm" title="Khóa thiết bị — chỉ hiện một lần"
      description="Sao chép khóa ngay. Bạn sẽ không xem lại được; nếu mất, hãy thu hồi và cấp thiết bị mới."
      footer={<Button disabled={!saved} onClick={onClose}>Đóng</Button>}>
      <div className="grid gap-4">
        <p className="text-sm text-ink-700">Thiết bị: <strong>{created.label}</strong></p>
        <CopyField label="Khóa thiết bị" value={created.apiKey} help="Dán khóa này vào màn hình Soát vé trên thiết bị." />
        <Checkbox label="Tôi đã lưu khóa này ở nơi an toàn" checked={saved} onChange={(e) => setSaved(e.target.checked)} />
      </div>
    </Modal>
  );
}

function Inner({ event }) {
  const id = event.eventId;
  const res = useLoad((s) => opsApi.devices(id, s), [id]);
  const online = useOnlineStatus();
  const toast = useToast();
  const [creating, setCreating] = useState(false), [created, setCreated] = useState(null), [revoking, setRevoking] = useState(null), [revokeError, setRevokeError] = useState('');
  const doRevoke = async () => {
    setRevokeError('');
    try { await opsApi.revokeDevice(revoking.deviceId); toast({ tone: 'success', title: `Đã thu hồi “${revoking.label}”` }); setRevoking(null); res.reload(); }
    catch (err) { setRevokeError(classify(err).message); }
  };
  const columns = [
    { key: 'label', header: 'Tên', primary: true, render: (d) => <span className="font-semibold text-ink-900">{d.label}</span> },
    { key: 'scope', header: 'Phạm vi', render: (d) => (d.eventId ? 'Sự kiện này' : <Badge tone="warning" icon="alert">Mọi sự kiện</Badge>) },
    { key: 'status', header: 'Trạng thái', render: (d) => <StatusChip domain="device" value={d.status} /> },
    { key: 'created', header: 'Tạo lúc', render: (d) => <DateTime value={d.createdAt} /> },
    { key: 'seen', header: 'Thấy lần cuối', render: (d) => (d.lastSeenAt ? <DateTime value={d.lastSeenAt} /> : 'Chưa từng') },
    { key: 'act', header: 'Thao tác', render: (d) => (d.status === 'ACTIVE'
      ? <Button variant="danger" size="sm" disabled={!online} onClick={() => { setRevokeError(''); setRevoking(d); }} aria-label={`Thu hồi thiết bị ${d.label}`}>Thu hồi</Button>
      : <span className="text-sm text-ink-600">Đã thu hồi {d.revokedAt && <DateTime value={d.revokedAt} mode="date" />}</span>) },
  ];
  return (
    <div className="flex flex-col gap-6">
      <Card>
        <CardHeader title="Thiết bị soát vé" description="Mỗi thiết bị có một khóa riêng. Khóa chỉ hiện một lần lúc cấp."
          actions={<Button icon="plus" onClick={() => setCreating(true)} disabled={!online || event.status === 'CANCELLED'}>Cấp thiết bị</Button>} />
        {!online && <Alert tone="warning" title="Đang ngoại tuyến" className="mb-4">Cấp và thu hồi thiết bị cần kết nối. Danh sách bên dưới là lần tải gần nhất.</Alert>}
        {event.status === 'CANCELLED' && <Alert tone="warning" title="Sự kiện đã hủy" className="mb-4">Không thể cấp thêm thiết bị cho sự kiện đã hủy.</Alert>}
        <StaleBanner res={res} label="Danh sách thiết bị" />
        <DataState res={res}>
          {(rows) => (
            <Table caption="Thiết bị soát vé của sự kiện" columns={columns} rows={rows} getRowKey={(d) => d.deviceId} busy={res.loading}
              empty={<EmptyState icon="device" title="Chưa có thiết bị" description="Cấp thiết bị để bắt đầu soát vé." action={<Button icon="plus" onClick={() => setCreating(true)} disabled={!online}>Cấp thiết bị</Button>} />} />
          )}
        </DataState>
      </Card>
      <OfflineInfo />
      <CreateDevice eventId={id} open={creating} onClose={() => setCreating(false)} onCreated={(c) => { setCreating(false); setCreated(c); res.reload(); }} />
      {created && <KeyOnce created={created} onClose={() => setCreated(null)} />}
      <ConfirmDialog open={Boolean(revoking)} onClose={() => setRevoking(null)} onConfirm={doRevoke} title={`Thu hồi “${revoking?.label ?? ''}”?`}
        description="Thu hồi là vĩnh viễn." confirmLabel="Thu hồi thiết bị" error={revokeError}
        consequences={['Thiết bị sẽ nhận kết quả “đã bị thu hồi” ở mọi lần quét sau.', 'Lượt quét ngoại tuyến chưa gửi của thiết bị này cần Quản trị viên khôi phục.']} />
    </div>
  );
}
