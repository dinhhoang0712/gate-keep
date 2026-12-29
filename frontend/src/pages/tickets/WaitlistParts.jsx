import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Button, Icon, StatusChip, formatDateTime } from '../../components/ui';
import { ConfirmDialog, Countdown } from '../../components/ui/extra';
import { ticketService } from '../../services/ticketService';
import { apiErrorText } from './ticketModel';

/** One waitlist entry as a card (used on /me and /me/waitlist). `onChanged(entryId)` is called after a successful DELETE. */
export function WaitlistCard({ entry, onChanged, now }) {
  const navigate = useNavigate();
  const [confirm, setConfirm] = useState(false);
  const [error, setError] = useState('');
  const offered = entry.status === 'OFFERED';
  const active = offered || entry.status === 'WAITING';
  const expiry = entry.offerExpiresAt ? Date.parse(entry.offerExpiresAt) : null;
  const expired = offered && expiry != null && expiry <= now;
  const title = entry.eventName || 'Sự kiện (chưa có tên)';

  const leave = async () => {
    setError('');
    try { await ticketService.leaveWaitlist(entry.entryId); setConfirm(false); onChanged?.(entry.entryId); }
    catch (err) {
      const st = err?.response?.status;
      setError(st === 409 && offered ? 'Đơn đang được thanh toán nên chưa thể từ chối; mục vẫn còn lời mời.' : apiErrorText(err, 'Không thực hiện được. Vui lòng thử lại.'));
      if (st === 404) onChanged?.(entry.entryId);
    }
  };

  return (
    <article className={`grid min-w-0 gap-3 rounded-xl border bg-surface p-4 shadow-card ${offered && !expired ? 'border-brand-300' : 'border-ink-200'}`} aria-label={`${title}, ${entry.quantity} vé`}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <h3 className="min-w-0 break-words text-base font-bold leading-snug text-ink-950">{title}</h3>
        <StatusChip domain="waitlist" value={expired ? 'EXPIRED' : entry.status} />
      </div>
      <p className="text-sm text-ink-700">Số vé: <strong className="font-semibold text-ink-900">{entry.quantity}</strong>
        {entry.createdAt && <> · Vào hàng chờ {formatDateTime(entry.createdAt)}</>}</p>
      {offered && !expired && (expiry != null
        ? <Countdown expiresAt={entry.offerExpiresAt} label="Lời mời còn hiệu lực" calmText="Suất mua đang dành cho bạn" expiredText="Lời mời đã hết hạn" />
        : <p className="flex items-center gap-2 text-sm font-medium text-brand-800"><Icon name="clock" size={16} />Lời mời còn hiệu lực — hãy thanh toán sớm.</p>)}
      {expired && <p className="flex items-center gap-2 text-sm text-ink-700"><Icon name="ban" size={16} />Hết hạn lúc {formatDateTime(entry.offerExpiresAt)}.</p>}
      {entry.status === 'WAITING' && <p className="text-sm text-ink-600">Hệ thống xét theo số vé phù hợp khi có vé trả lại, không theo thứ tự cố định.</p>}
      {entry.failureReason && <p className="flex items-start gap-2 text-sm text-ink-800"><Icon name="info" size={16} className="mt-0.5 shrink-0" /><span>{entry.failureReason}</span></p>}
      {error && !confirm && <Alert tone="danger">{error}</Alert>}
      {active && !expired && (
        <div className="flex flex-wrap gap-2">
          {offered && entry.reservationId && <Button icon="wallet" onClick={() => navigate(`/checkout/${entry.reservationId}`)}>Thanh toán ngay</Button>}
          <Button variant="secondary" onClick={() => { setError(''); setConfirm(true); }}>{offered ? 'Từ chối lời mời' : 'Rời hàng chờ'}</Button>
        </div>
      )}
      <ConfirmDialog open={confirm} onClose={() => setConfirm(false)} onConfirm={leave} error={error}
        title={offered ? 'Từ chối lời mời?' : 'Rời hàng chờ?'} confirmLabel={offered ? 'Từ chối lời mời' : 'Rời hàng chờ'} cancelLabel="Ở lại"
        description={offered ? 'Lời mời sẽ được chuyển cho người khác.' : `Bạn sẽ mất chỗ trong hàng chờ của "${title}".`} />
    </article>
  );
}
