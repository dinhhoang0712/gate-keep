import VerifyEmailGate from '../auth/VerifyEmailGate';
import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { Alert, Badge, Button, EmptyState, ErrorState, Icon, PageHeader, Skeleton, formatDateTime } from '../../components/ui';
import { CopyField, StubCard } from '../../components/ui/extra';
import { TICKET_STATES } from '../../components/ui/extraLogic';
import { useOnlineStatus } from '../../hooks';
import { useAuth } from '../../contexts/useAuth';
import { ticketService } from '../../services/ticketService';
import QrImage from './QrImage';
import TransferFlow from './TransferFlow';
import { StaleNotice, Thumb } from './shared';
import useNow from './useNow';
import { apiErrorText, eventTitle, isEmailNotVerifiedError, qrReasonText, shortId, ticketVisualState, transferReasonText } from './ticketModel';
import useResource from './useResource';
import { clearTicketCache } from './useResource';

function Fact({ label, children }) {
  return <div className="min-w-0"><dt className="text-[0.6875rem] font-bold uppercase tracking-[0.08em] text-ink-500">{label}</dt><dd className="mt-0.5 break-words text-sm font-semibold text-ink-900">{children}</dd></div>;
}

export default function TicketDetailPage() {
  const { ticketId } = useParams();
  const navigate = useNavigate();
  const { user } = useAuth();
  const online = useOnlineStatus();
  const now = useNow(60000);
  const { data: ticket, loading, error, reload, updatedAt, stale } = useResource(`ticket:${ticketId}`, (signal) => ticketService.getTicketById(ticketId, { signal }));
  const [transferOpen, setTransferOpen] = useState(false);
  const [notice, setNotice] = useState(null);
  const [sending, setSending] = useState(false);
  const breadcrumb = [{ label: 'Vé của tôi', to: '/me/tickets' }, { label: ticket ? eventTitle(ticket) : 'Chi tiết vé' }];

  if (loading) return <div><PageHeader title="Chi tiết vé" breadcrumb={breadcrumb} /><div role="status" aria-busy="true"><span className="sr-only">Đang tải vé</span><Skeleton className="h-72 w-full rounded-xl" /></div></div>;
  if (error && !ticket) {
    const st = error?.response?.status;
    return (
      <div><PageHeader title="Chi tiết vé" breadcrumb={breadcrumb} />
        {isEmailNotVerifiedError(error, user) ? <VerifyEmailGate force action="xem vé và mã QR" onVerified={reload} />
          : st === 404 ? <EmptyState icon="ticket" title="Không tìm thấy vé" description="Vé không tồn tại hoặc không thuộc tài khoản của bạn." action={<Button onClick={() => navigate('/me/tickets')}>Về vé của tôi</Button>} />
          : <ErrorState title="Không tải được vé" description={apiErrorText(error, error.message, user)} onRetry={reload} />}
      </div>
    );
  }

  const vs = ticketVisualState(ticket, now);
  const meta = TICKET_STATES[vs];
  const showQr = vs === 'ISSUED' && ticket.canDisplayQr && ticket.qrPayload;
  const qrReason = qrReasonText(ticket);
  const transferReason = transferReasonText(ticket);
  const ev = ticket.event;

  const resend = async () => {
    setSending(true); setNotice(null);
    try { await ticketService.resendTicketEmail(ticket.ticketId); setNotice({ tone: 'success', text: `Đã gửi yêu cầu gửi email vé tới ${ticket.holderEmail || 'email của vé'}. Hãy kiểm tra hộp thư (kể cả thư rác).` }); }
    catch (err) { setNotice({ tone: 'danger', text: apiErrorText(err, 'Không gửi lại được email.') }); }
    finally { setSending(false); }
  };
  const transferred = ({ toEmail }) => {
    setTransferOpen(false); clearTicketCache();
    setNotice({ tone: 'success', text: `Đã chuyển vé tới ${toEmail}. Vé của bạn không còn hiệu lực.` });
    reload();
  };

  const side = showQr ? (
    <>
      <div className="w-full rounded-lg border border-ink-200 bg-white p-3 shadow-card"><QrImage payload={ticket.qrPayload} ticketId={ticket.ticketId} /></div>
      <p className="text-sm text-ink-700">Tăng độ sáng màn hình khi quét</p>
    </>
  ) : (
    <div className="grid justify-items-center gap-2 px-2 py-4 text-ink-700">
      <Icon name={vs === 'ISSUED' ? 'lock' : meta.icon} size={32} />
      <p className="text-base font-bold text-ink-900">{vs === 'ISSUED' ? 'Chưa thể hiển thị mã QR' : meta.label}</p>
      <p className="text-sm leading-snug">{qrReason || meta.note || 'Mã QR không khả dụng lúc này.'}</p>
    </div>
  );

  return (
    <div>
      <PageHeader title={eventTitle(ticket)} breadcrumb={breadcrumb}
        status={<Badge tone={meta.tone} icon={meta.icon}>{meta.label}</Badge>} />
      <StaleNotice updatedAt={updatedAt} error={stale ? error : null} onRetry={reload} />
      <div role="status" aria-live="polite">
        {notice && <Alert tone={notice.tone} className="mb-4">{notice.text}</Alert>}
      </div>
      <StubCard muted={vs !== 'ISSUED'} side={side} className="tk-detail" sideClassName="min-w-0">
        <div className="flex items-start gap-3">
          <Thumb url={ev?.bannerUrl} className="size-16 shrink-0" />
          <div className="min-w-0 grid gap-1 text-sm text-ink-700">
            {ev ? (<>
              <p className="flex items-center gap-2"><Icon name="calendar" size={16} className="text-ink-500" />{formatDateTime(ev.startsAt)}{ev.endsAt ? ` – ${formatDateTime(ev.endsAt)}` : ''}</p>
              {ev.venue && <p className="flex items-start gap-2"><Icon name="home" size={16} className="mt-0.5 shrink-0 text-ink-500" /><span className="break-words">{ev.venue}</span></p>}
            </>) : <p>Thông tin sự kiện không khả dụng.</p>}
          </div>
        </div>
        <dl className="grid grid-cols-2 gap-x-4 gap-y-3 border-t border-dashed border-ink-300 pt-3">
          <Fact label="Người giữ vé">{ticket.holderName || '–'}</Fact>
          <Fact label="Số lượt vào">{ticket.maxEntries}</Fact>
          <Fact label="Hiệu lực từ">{formatDateTime(ticket.validFrom) || '–'}</Fact>
          <Fact label="Hiệu lực đến">{formatDateTime(ticket.validUntil) || '–'}</Fact>
          {ticket.canTransfer && ticket.transferDeadline && <Fact label="Hạn chuyển nhượng">{formatDateTime(ticket.transferDeadline)}</Fact>}
          {ticket.remainingTransfers != null && <Fact label="Lượt chuyển còn lại">{ticket.remainingTransfers}</Fact>}
        </dl>
        <CopyField label="Mã vé" value={shortId(ticket.ticketId)} help={`Mã đầy đủ: ${ticket.ticketId}`} />
        {vs === 'ISSUED' && !ticket.canTransfer && transferReason && <p className="flex items-start gap-2 text-sm text-ink-700"><Icon name="info" size={16} className="mt-0.5 shrink-0" />{transferReason}</p>}
        <div className="flex flex-wrap gap-2 pt-1">
          <Button icon="swap" disabled={!ticket.canTransfer || !online} onClick={() => setTransferOpen(true)}>Chuyển nhượng</Button>
          <Button variant="secondary" icon="refresh" loading={sending} loadingLabel="Đang gửi" disabled={!ticket.canResend || !online} onClick={resend}>Gửi lại email vé</Button>
        </div>
        {!online && <p className="text-sm text-ink-700">Cần kết nối mạng để chuyển nhượng hoặc gửi lại email.</p>}
      </StubCard>
      <TransferFlow ticket={ticket} open={transferOpen} onClose={() => setTransferOpen(false)} onDone={transferred} />
    </div>
  );
}
