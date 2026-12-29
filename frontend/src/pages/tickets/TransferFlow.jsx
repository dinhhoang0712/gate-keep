import { useState } from 'react';
import { Alert, Button, Input, Modal, formatDateTime } from '../../components/ui';
import { ConfirmDialog } from '../../components/ui/extra';
import { ticketService } from '../../services/ticketService';
import { apiErrorText, eventTitle, isEmail, shortId } from './ticketModel';

/** CUS-04: form -> explicit confirmation -> POST /api/ticket/{id}/transfer. Closing the form with typed data asks first. */
export default function TransferFlow({ ticket, open, onClose, onDone }) {
  const [toEmail, setToEmail] = useState('');
  const [holderName, setHolderName] = useState('');
  const [touched, setTouched] = useState(false);
  const [step, setStep] = useState('form');
  const [error, setError] = useState('');
  const [discard, setDiscard] = useState(false);
  const emailError = touched && !isEmail(toEmail) ? 'Nhập một địa chỉ email hợp lệ.' : '';
  const dirty = Boolean(toEmail || holderName);
  const reset = () => { setToEmail(''); setHolderName(''); setTouched(false); setStep('form'); setError(''); setDiscard(false); };
  const close = () => { reset(); onClose(); };
  const requestClose = () => (dirty ? setDiscard(true) : close());
  const next = (e) => { e.preventDefault(); setTouched(true); if (isEmail(toEmail)) setStep('confirm'); };
  const submit = async () => {
    setError('');
    try {
      const res = await ticketService.transferTicket(ticket.ticketId, { toEmail: toEmail.trim(), ...(holderName.trim() ? { holderName: holderName.trim() } : {}) });
      const sent = toEmail.trim();
      reset();
      onDone({ toEmail: res?.toEmail || sent, newTicketId: res?.newTicketId });
    } catch (err) {
      setError(apiErrorText(err, 'Không chuyển nhượng được vé.'));
      setStep('form');
    }
  };
  const remaining = ticket.remainingTransfers;
  return (
    <>
      <Modal open={open && step === 'form' && !discard} onClose={requestClose} title="Chuyển nhượng vé"
        description={`${eventTitle(ticket)} · mã ${shortId(ticket.ticketId)}`}
        footer={<><Button variant="secondary" onClick={requestClose}>Hủy</Button><Button type="submit" form="transfer-form" iconRight="arrowRight">Tiếp tục</Button></>}>
        <form id="transfer-form" onSubmit={next} noValidate className="grid gap-4">
          {error && <Alert tone="danger" title="Chưa chuyển được vé">{error}</Alert>}
          <Input label="Email người nhận" type="email" autoComplete="off" required value={toEmail} onChange={(e) => setToEmail(e.target.value)}
            onBlur={() => setTouched(true)} error={emailError} data-autofocus />
          <Input label="Tên người nhận" optional value={holderName} onChange={(e) => setHolderName(e.target.value)} maxLength={120} />
          <Alert tone="info">
            {remaining != null ? `Còn ${remaining} lần chuyển. ` : ''}{ticket.transferDeadline ? `Hạn chuyển: ${formatDateTime(ticket.transferDeadline)}.` : ''}
          </Alert>
        </form>
      </Modal>
      <ConfirmDialog open={open && step === 'confirm'} onClose={() => setStep('form')} onConfirm={submit}
        title="Xác nhận chuyển nhượng" tone="primary" confirmLabel="Chuyển nhượng" cancelLabel="Giữ lại vé"
        description={`Chuyển vé cho ${toEmail.trim()}`}
        consequences={['Vé của bạn ngừng hiệu lực ngay sau khi chuyển.', 'Người nhận nhận một vé mới; mã QR cũ không dùng được.', 'Không thể thu hồi. Mỗi vé chỉ chuyển được số lần giới hạn.']}
        error={error} />
      <ConfirmDialog open={open && discard} onClose={() => setDiscard(false)} onConfirm={close}
        title="Bỏ thông tin đã nhập?" tone="primary" confirmLabel="Bỏ và thoát" cancelLabel="Tiếp tục nhập"
        description="Thông tin người nhận chưa được lưu." />
    </>
  );
}
