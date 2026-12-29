import { useState } from 'react';
import { Link } from 'react-router-dom';
import { cx } from './cx';
import Icon from './Icon';
import { Badge } from './Badge';
import { formatDateRange, formatMoney } from './format';
import DateTab from './DateTab';
import { eventCardStatus } from './extraLogic';
import { DISPLAY } from './extraStyles';
import './StubCard.css';

/**
 * Event list card (16:9 banner, date tab, category chip, title on paper, meta, dashed footer).
 * Props: title, startsAt, endsAt, venue, category, bannerUrl (null => branded placeholder, no stock art), to (router link),
 *  fromPriceCents (shown ONLY when present; 0 => "Miễn phí"), status/salesStartAt/soldOut (feed the "Còn N ngày" status), now (tests), onClick, className.
 * Whole card is one link (single tab stop); the image is decorative (alt="") because the title sits beside it.
 */
export default function EventCard({ title, startsAt, endsAt, venue, category, bannerUrl, to, fromPriceCents, status, salesStartAt, soldOut, now, onClick, className }) {
  const [broken, setBroken] = useState(false);
  const [mountedAt] = useState(() => Date.now());
  const st = eventCardStatus({ status, startsAt, endsAt, salesStartAt, soldOut, now: now ?? mountedAt });
  const price = fromPriceCents === null || fromPriceCents === undefined ? '' : formatMoney(fromPriceCents, { freeLabel: true });
  const Tag = to ? Link : 'div';
  const dim = st.key === 'ended' || st.key === 'cancelled';
  return (
    <Tag {...(to ? { to } : {})} onClick={onClick}
      className={cx('xd-card-hover group flex min-w-0 flex-col overflow-hidden rounded-xl border border-ink-200 bg-surface text-inherit no-underline shadow-card transition duration-200 hover:-translate-y-0.5 hover:shadow-raised focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500', className)}>
      <div className={cx('xd-banner aspect-video', (!bannerUrl || broken) && 'xd-banner-ph', dim && 'grayscale')}>
        {bannerUrl && !broken ? <img src={bannerUrl} alt="" loading="lazy" onError={() => setBroken(true)} />
          : <Icon name="ticket" size={40} className="opacity-70" />}
        <DateTab value={startsAt} className="absolute left-3.5 top-3.5 z-[2]" />
        {category && <span className="absolute right-3 top-3.5 z-[2] rounded-full bg-white px-2.5 py-0.5 text-xs font-semibold text-ink-800 shadow-card">{category}</span>}
      </div>
      <div className="flex flex-1 flex-col gap-2.5 px-4 pb-4 pt-4">
        <h3 className={cx(DISPLAY, 'line-clamp-2 min-h-[2.9rem] text-lg font-bold leading-[1.45rem] text-ink-950')}>{title}</h3>
        <p className="flex items-start gap-2 text-sm leading-[1.35rem] text-ink-600"><Icon name="calendar" size={16} className="mt-0.5 text-ink-500" /><span>{formatDateRange(startsAt, endsAt)}</span></p>
        {venue && <p className="flex items-start gap-2 text-sm leading-[1.35rem] text-ink-600"><Icon name="home" size={16} className="mt-0.5 text-ink-500" /><span className="min-w-0 break-words">{venue}</span></p>}
        <div className="mt-auto flex items-center justify-between gap-2 border-t border-dashed border-ink-300 pt-3">
          <div className="min-w-0">
            {st.label && <Badge tone={st.tone} icon={st.key === 'ended' ? 'clock' : st.key === 'soon' ? 'clock' : st.key === 'cancelled' || st.key === 'soldout' ? 'ban' : 'dot'}>{st.label}</Badge>}
            {price && <p className="mt-1 text-sm font-semibold text-ink-900">{fromPriceCents === 0 ? price : `Từ ${price}`}</p>}
          </div>
          <span className="inline-flex shrink-0 items-center gap-1 text-sm font-semibold text-brand-700">Xem chi tiết<Icon name="arrowRight" size={16} className="transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none" /></span>
        </div>
      </div>
    </Tag>
  );
}
