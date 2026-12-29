import { cx } from './cx';
import Icon from './Icon';
import { Badge } from './Badge';
import StubCard from './StubCard';
import { formatDateTime } from './format';
import { DISPLAY, EYEBROW } from './extraStyles';
import { TICKET_STATES } from './extraLogic';


/**
 * Ticket on a stub. The QR is NEVER generated here: pass it as `children` (the QR slot). It renders only when
 * state === 'ISSUED' and canDisplayQr !== false; otherwise a static explanation replaces it (no transition drama).
 * Props: state (TICKET_STATES key), title, kicker, startsAt, venue, fields [{label, value, mono}], actions (node),
 *  canDisplayQr (default true), qrUnavailableReason (text for ISSUED without QR), qrHint, children (QR slot), serial.
 */
export default function TicketQrCard({ state = 'ISSUED', title, kicker, startsAt, venue, fields = [], actions, canDisplayQr = true, qrUnavailableReason, qrHint = 'Tăng độ sáng màn hình khi quét', serial, children, className }) {
  const meta = TICKET_STATES[state] ?? TICKET_STATES.ISSUED;
  const live = state === 'ISSUED';
  const showQr = live && canDisplayQr !== false && children;
  const side = showQr ? (
    <>
      <div className="rounded-lg border border-ink-200 bg-white p-2 shadow-card [&_canvas]:block [&_canvas]:size-[6.5rem] [&_img]:block [&_img]:size-[6.5rem] [&_svg]:block [&_svg]:size-[6.5rem]">{children}</div>
      <p className="text-xs text-ink-600">{qrHint}</p>
    </>
  ) : (
    <div className="grid justify-items-center gap-2 text-ink-600">
      <Icon name={live ? 'lock' : meta.icon} size={26} />
      <p className="text-sm font-medium leading-snug">{live ? (qrUnavailableReason || 'Chưa thể hiển thị mã QR lúc này.') : meta.note}</p>
    </div>
  );
  return (
    <StubCard muted={!live} stackOnMobile side={side} className={className} aria-label={title ? `Vé: ${title}, ${meta.label}` : undefined}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        {kicker && <p className={EYEBROW}>{kicker}</p>}
        <Badge tone={meta.tone} icon={meta.icon} className="ml-auto">{meta.label}</Badge>
      </div>
      <h3 className={cx(DISPLAY, 'text-xl font-bold leading-snug text-ink-950')}>{title}</h3>
      {(startsAt || venue) && (
        <div className="grid gap-1 text-sm text-ink-600">
          {startsAt && <p className="flex items-center gap-2"><Icon name="calendar" size={16} className="text-ink-500" />{formatDateTime(startsAt)}</p>}
          {venue && <p className="flex items-center gap-2"><Icon name="home" size={16} className="text-ink-500" /><span className="min-w-0 break-words">{venue}</span></p>}
        </div>
      )}
      {fields.length > 0 && (
        <dl className="mt-1 grid grid-cols-2 gap-x-4 gap-y-3 border-t border-dashed border-ink-300 pt-3 sm:grid-cols-3">
          {fields.map((f) => (
            <div key={f.label} className="min-w-0">
              <dt className="text-[0.6875rem] font-bold uppercase tracking-[0.08em] text-ink-500">{f.label}</dt>
              <dd className={cx('mt-0.5 break-words text-sm font-semibold text-ink-900', f.mono && 'font-mono text-xs tracking-wide')}>{f.value}</dd>
            </div>
          ))}
        </dl>
      )}
      {serial && <p className="font-mono text-xs tracking-wider text-ink-600">{serial}</p>}
      {actions && <div className="flex flex-wrap gap-2 pt-1">{actions}</div>}
    </StubCard>
  );
}
