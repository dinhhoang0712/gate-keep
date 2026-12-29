import { useState } from 'react';
import { Badge, Card, Money, DateTime, Skeleton } from '../../components/ui';
import { KeyValueList } from '../../components/ui/extra';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { imageUrl } from '../../utils/eventPresentation';

/** Event banner + facts (never a fake photo: neutral placeholder when bannerUrl is absent). */
export function EventMini({ event, loading }) {
  const src = imageUrl(event?.bannerUrl, 'thumbnail', TICKETING_SERVICE_URL);
  const [brokenSrc, setBrokenSrc] = useState(null);
  if (loading) return <div className="flex gap-3"><Skeleton className="size-16 rounded-lg" /><Skeleton lines={2} className="flex-1" /></div>;
  if (!event) return <p className="text-sm text-ink-600">Không tải được thông tin sự kiện.</p>;
  return (
    <div className="flex items-center gap-3">
      {src && brokenSrc !== src
        ? <img src={src} alt="" onError={() => setBrokenSrc(src)} className="size-16 shrink-0 rounded-lg object-cover" />
        : <span aria-hidden="true" className="grid size-16 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-700 font-bold text-xl">{(event.name || 'E').slice(0, 1).toUpperCase()}</span>}
      <div className="min-w-0">
        <p className="font-semibold text-ink-900 break-words">{event.name}</p>
        <p className="text-sm text-ink-600 break-words">{event.venue}{event.startsAt && <> · <DateTime value={event.startsAt} /></>}</p>
      </div>
    </div>
  );
}

/** Totals block: every number comes from the server (quote or reservation). */
export function Totals({ grossCents, discountCents, totalCents, couponCode, bundleSize, quantity, className }) {
  return (
    <dl className={className}>
      {quantity != null && <Row k={bundleSize > 1 ? `Số lượng (${quantity} gói × ${bundleSize} vé)` : 'Số lượng'} v={`${quantity}`} />}
      {grossCents != null && discountCents > 0 && <Row k="Tạm tính" v={<Money cents={grossCents} />} />}
      {discountCents > 0 && <Row k={<>Giảm giá {couponCode && <Badge tone="success">{couponCode}</Badge>}</>} v={<span className="text-success-800">− <Money cents={discountCents} /></span>} />}
      <div className="mt-2 flex items-baseline justify-between gap-3 border-t border-ink-200 pt-3">
        <dt className="font-semibold text-ink-900">Tổng thanh toán</dt>
        <dd className="text-2xl font-bold text-ink-950" data-testid="total"><Money cents={totalCents} display free /></dd>
      </div>
    </dl>
  );
}
const Row = ({ k, v }) => <div className="flex items-baseline justify-between gap-3 py-1 text-sm"><dt className="text-ink-700">{k}</dt><dd className="font-medium text-ink-900 text-right">{v}</dd></div>;

export function Facts({ items }) { return <Card padded className="!p-4"><KeyValueList items={items} layout="inline" /></Card>; }
