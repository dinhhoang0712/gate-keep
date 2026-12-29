import { useRef, useState } from 'react';
import { Alert, Button, Select, Textarea } from '../../components/ui';
import { ConfirmDialog, SectionHeader } from '../../components/ui/extra';
import { api, apiError } from './workspaceApi';
import { useAsync } from './useAsync';
import { useEventWorkspace } from './workspaceContext';
import { parseGuests } from './workspaceUtils';

const newKey = () => (globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`).replace(/[^A-Za-z0-9_.:-]/g, '').slice(0, 64);

export default function GuestsTab() {
  const { event, can, reload } = useEventWorkspace();
  const types = useAsync((s) => api.ticketTypes(event.eventId, s), [event.eventId]);
  const [typeId, setTypeId] = useState(''); const [text, setText] = useState('');
  const [error, setError] = useState(''); const [guests, setGuests] = useState(null); const [confirming, setConfirming] = useState(false);
  const [outcome, setOutcome] = useState(null);
  // Idempotency-Key is bound to the exact request: a retry after a network failure re-sends the SAME key (no double issuing);
  // a changed list or ticket type gets a new key.
  const keyRef = useRef({ signature: '', key: '' });
  const keyFor = (signature) => { if (keyRef.current.signature !== signature) keyRef.current = { signature, key: newKey() }; return keyRef.current.key; };

  function review(e) {
    e.preventDefault(); setError(''); setOutcome(null);
    if (!typeId) { setError('Chọn loại vé sẽ phát cho khách mời.'); return; }
    try { setGuests(parseGuests(text)); setConfirming(true); } catch (err) { setError(err.message); }
  }
  async function send() {
    const signature = JSON.stringify([typeId, guests]);
    const key = keyFor(signature);
    try {
      const issued = await api.inviteGuests(event.eventId, { ticketTypeId: typeId, guests }, key);
      setOutcome({ kind: 'ok', count: Array.isArray(issued) ? issued.length : guests.length });
      keyRef.current = { signature: '', key: '' }; setText(''); setConfirming(false); reload();
    } catch (e) {
      const info = apiError(e);
      const definitive = [400, 403, 404, 409, 422, 429].includes(info.status);
      setOutcome(definitive ? { kind: 'fail', message: info.message } : { kind: 'uncertain', message: info.message });
      setConfirming(false);
    }
  }
  const options = (types.data || []).map((t) => ({ value: t.ticketTypeId, label: `${t.name} (còn ${t.remaining})` }));
  return (
    <div className="max-w-3xl space-y-4">
      <SectionHeader title="Khách mời" description="Phát vé miễn phí cho danh sách khách. Vé mời trừ vào quota; hệ thống gửi email cho từng khách." />
      {!can.invite && <Alert tone="warning">Sự kiện đã kết thúc hoặc đã hủy nên không thể phát vé mời.</Alert>}
      {outcome?.kind === 'ok' && <Alert tone="success" title="Đã phát vé mời">{outcome.count} vé đã được phát hành và gửi email.</Alert>}
      {outcome?.kind === 'fail' && <Alert tone="danger" title="Không phát được vé">{outcome.message} Không có vé nào được phát.</Alert>}
      {outcome?.kind === 'uncertain' && <Alert tone="warning" title="Chưa xác nhận được kết quả">{outcome.message} Có thể một số vé đã được phát. Bấm "Phát vé mời" lại với cùng danh sách: mã Idempotency-Key giữ nguyên nên hệ thống không phát trùng.</Alert>}
      <form onSubmit={review} noValidate className="space-y-4 rounded-xl border border-ink-200 bg-surface p-5 shadow-card">
        <fieldset disabled={!can.invite} className="space-y-4">
          <Select label="Loại vé" required value={typeId} onChange={(e) => setTypeId(e.target.value)} placeholder={types.loading ? 'Đang tải…' : options.length ? 'Chọn loại vé' : 'Chưa có loại vé'} options={options} error={types.error?.message} />
          <Textarea label="Danh sách khách" required rows={9} value={text} onChange={(e) => setText(e.target.value)} placeholder={'Nguyễn Minh Anh, anh@example.com\nTrần Hoàng Nam, nam@example.com'}
            help="Mỗi dòng: Họ tên, email. Từ 1 đến 200 khách. Cả danh sách được xử lý cùng nhau: thiếu quota thì không vé nào được phát." />
          {error && <Alert tone="danger">{error}</Alert>}
          <Button type="submit">Xem lại và phát vé</Button>
        </fieldset>
      </form>
      <ConfirmDialog open={confirming} onClose={() => setConfirming(false)} onConfirm={send} tone="primary" title="Phát vé mời?" confirmLabel="Phát vé mời" cancelLabel="Quay lại"
        description={`Phát ${guests?.length ?? 0} vé miễn phí cho khách trong danh sách.`}
        consequences={['Mỗi khách nhận một vé và một email.', 'Số vé được trừ vào quota của loại vé.', 'Thao tác gửi kèm Idempotency-Key nên có thể thử lại an toàn.']} />
    </div>
  );
}
