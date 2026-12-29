import { useEffect, useState } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import useOnlineStatus from '../../hooks/useOnlineStatus';
import { bannerModel } from './extraLogic';
import { TONE_BOX } from './extraStyles';
import './Countdown.css';

/**
 * Connectivity banner (motion-spec 14). Props: online (override; default navigator.onLine), pending (queued scans), syncState ('idle'|'syncing'|'synced'),
 *  conflicts (count), onViewConflicts, debounceMs (1500: offline shows only after sustained loss), collapseMs (4000 after "Đã đồng bộ"), className.
 * Pushes content (never overlays the scan target); role="status" polite; text states the consequence ("kết quả là TẠM THỜI").
 * Flapping within debounceMs produces no UI. Conflicts keep the banner open.
 */
export default function OfflineBanner({ online, pending = 0, syncState = 'idle', conflicts = 0, onViewConflicts, debounceMs = 1500, collapseMs = 4000, className }) {
  const browserOnline = useOnlineStatus();
  const isOnline = online ?? browserOnline;
  const [confirmedOffline, setConfirmedOffline] = useState(false);
  const [dismissedSynced, setDismissedSynced] = useState(false);

  useEffect(() => {
    if (isOnline) { const t = setTimeout(() => setConfirmedOffline(false), 0); return () => clearTimeout(t); }
    const t = setTimeout(() => setConfirmedOffline(true), debounceMs);
    return () => clearTimeout(t);
  }, [isOnline, debounceMs]);
  useEffect(() => {
    if (syncState !== 'synced' || conflicts > 0) { const t = setTimeout(() => setDismissedSynced(false), 0); return () => clearTimeout(t); }
    const t = setTimeout(() => setDismissedSynced(true), collapseMs);
    return () => clearTimeout(t);
  }, [syncState, conflicts, collapseMs]);

  const m = bannerModel({ online: isOnline, offlineConfirmed: confirmedOffline, syncState, pending, conflicts });
  const visible = m.kind !== 'hidden' && !(m.kind === 'synced' && dismissedSynced);
  return (
    <div role="status" aria-live="polite" data-testid="offline-banner" className={cx('grid transition-[grid-template-rows] duration-200 motion-reduce:transition-none', visible ? 'grid-rows-[1fr]' : 'grid-rows-[0fr]', className)}>
      <div className="min-h-0 overflow-hidden">
        {visible && (
          <div className={cx('flex flex-wrap items-center gap-x-3 gap-y-1 border-b-2 px-4 py-2.5 text-sm font-semibold', TONE_BOX[m.tone], m.kind === 'offline' && 'border-dashed')}>
            <Icon name={m.icon} size={18} className={m.kind === 'syncing' ? 'xd-spin' : undefined} />
            <span className="min-w-0 flex-1">{m.text}</span>
            {m.kind === 'conflict' && onViewConflicts && <button type="button" onClick={onViewConflicts} className="font-bold underline focus-visible:outline-3 focus-visible:outline-brand-500">Xem danh sách</button>}
          </div>
        )}
      </div>
    </div>
  );
}

/** Small status pill for the gate header: "Đã kết nối" / "Ngoại tuyến" + "Hàng đợi: n". Always text + icon. dark = gate surface. */
export function NetworkStatus({ online, pending = 0, dark = false, className }) {
  const browserOnline = useOnlineStatus();
  const isOnline = online ?? browserOnline;
  const base = dark ? 'xd-pill-dark' : 'inline-flex items-center gap-1.5 whitespace-nowrap rounded-full border px-2.5 py-0.5 text-xs font-semibold';
  return (
    <span className={cx('inline-flex flex-wrap items-center gap-2', className)}>
      <span className={cx(base, dark ? (isOnline ? 'border-[#2f7a3d] bg-[#12301a] text-[#bff0c8]' : 'border-[#4a5f6b] bg-[#16222a] text-[#d6e0e5]') : (isOnline ? 'border-success-200 bg-success-50 text-success-800' : 'border-warning-200 bg-warning-50 text-warning-800'))}>
        <Icon name={isOnline ? 'check' : 'wifiOff'} size={14} />{isOnline ? 'Đã kết nối' : 'Ngoại tuyến'}
      </span>
      <span className={cx(base, dark ? 'border-[#8a5906] bg-[#2a2010] text-[#fdebb8]' : 'border-ink-200 bg-ink-100 text-ink-800')}><Icon name="clock" size={14} />Hàng đợi: {pending}</span>
    </span>
  );
}
