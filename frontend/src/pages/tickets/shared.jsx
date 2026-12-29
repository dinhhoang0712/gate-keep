import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Alert, Badge, Button, Icon, formatDateTime, formatDate } from '../../components/ui';
import { StubCard } from '../../components/ui/extra';
import { cx } from '../../components/ui/cx';
import { TICKET_STATES } from '../../components/ui/extraLogic';
import { useOnlineStatus } from '../../hooks';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { imageUrl } from '../../utils/eventPresentation';
import { eventTitle, shortId, ticketVisualState, qrReasonText } from './ticketModel';
import './tickets.css';

/** Banner thumbnail from `bannerUrl`; branded placeholder (no stock art) when absent or broken. */
export function Thumb({ url, className }) {
  const src = imageUrl(url, 'thumbnail', TICKETING_SERVICE_URL);
  const [brokenSrc, setBrokenSrc] = useState(null);
  const ph = !src || brokenSrc === src;
  return (
    <div className={cx('tk-thumb xd-banner', ph && 'xd-banner-ph', className)} aria-hidden="true">
      {ph ? <Icon name="ticket" size={26} className="opacity-70" /> : <img src={src} alt="" loading="lazy" onError={() => setBrokenSrc(src)} />}
    </div>
  );
}

/** Offline / stale banner: loaded data stays visible, with the time of the last successful fetch. */
export function StaleNotice({ updatedAt, error, onRetry }) {
  const online = useOnlineStatus();
  if (online && !error) return null;
  const at = updatedAt ? formatDateTime(new Date(updatedAt).toISOString()) : null;
  return (
    <Alert tone="warning" title={online ? 'Không làm mới được dữ liệu' : 'Bạn đang ngoại tuyến'} className="mb-4"
      action={onRetry && online ? <Button size="sm" variant="secondary" icon="refresh" onClick={onRetry}>Thử lại</Button> : undefined}>
      {at ? `Đang hiển thị dữ liệu đã tải lúc ${at}.` : 'Chưa có dữ liệu đã tải.'} Việc chuyển nhượng và gửi lại email cần kết nối mạng.
    </Alert>
  );
}

export function TicketCardSkeletons({ count = 6 }) {
  return (
    <div role="status" aria-busy="true" className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <span className="sr-only">Đang tải vé</span>
      {Array.from({ length: count }, (_, i) => <div key={i} className="ui-skeleton h-44 rounded-xl" aria-hidden="true" />)}
    </div>
  );
}

/** One ticket in a list: perforated stub, the whole stub area is a single link. */
export function TicketListCard({ ticket, now }) {
  const vs = ticketVisualState(ticket, now);
  const meta = TICKET_STATES[vs];
  const reason = qrReasonText(ticket);
  const ev = ticket.event;
  const showQr = ticket.canDisplayQr && vs === 'ISSUED';
  const title = eventTitle(ticket);
  const aria = `${title}, ${meta.label}${ev?.startsAt ? `, ${formatDate(ev.startsAt)}` : ''}`;
  return (
    <StubCard muted={vs !== 'ISSUED'} stackOnMobile className="h-full" side={(
      <div className="flex flex-col items-center gap-1 max-[25.99rem]:w-full max-[25.99rem]:flex-row max-[25.99rem]:justify-between max-[25.99rem]:gap-3">
        <Icon name={showQr ? 'ticket' : meta.icon} size={26} className={showQr ? 'text-brand-700' : 'text-ink-600'} />
        <p className="font-mono text-xs tracking-wider text-ink-600">{shortId(ticket.ticketId)}</p>
        <Link to={`/me/tickets/${ticket.ticketId}`} aria-label={`${showQr ? 'Xem vé và mã QR' : 'Xem chi tiết'}: ${aria}`}
          className="inline-flex min-h-11 items-center justify-center rounded-md px-2 text-center text-sm font-semibold leading-tight text-brand-800 underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600 before:absolute before:inset-0 before:content-['']">
          {showQr ? 'Xem vé & QR' : 'Xem chi tiết'}
        </Link>
      </div>
    )} sideClassName="relative">
      <div className="flex items-start gap-3">
        <Thumb url={ev?.bannerUrl} className="size-14 shrink-0" />
        <div className="min-w-0 flex-1">
          <h3 className="line-clamp-2 break-words text-base font-bold leading-snug text-ink-950">{title}</h3>
          {ev ? (
            <p className="mt-1 text-sm text-ink-600">{formatDateTime(ev.startsAt)}</p>
          ) : <p className="mt-1 text-sm text-ink-600">Thông tin sự kiện không khả dụng</p>}
        </div>
      </div>
      {ev?.venue && <p className="flex items-start gap-2 text-sm text-ink-600"><Icon name="home" size={16} className="mt-0.5 shrink-0 text-ink-500" /><span className="min-w-0 break-words">{ev.venue}</span></p>}
      <div className="flex flex-wrap items-center gap-2">
        <Badge tone={meta.tone} icon={meta.icon}>{meta.label}</Badge>
        <span className="text-sm text-ink-600">Vào tối đa {ticket.maxEntries} lượt</span>
      </div>
      {!showQr && reason && <p className="text-sm text-ink-700">{reason}</p>}
    </StubCard>
  );
}
