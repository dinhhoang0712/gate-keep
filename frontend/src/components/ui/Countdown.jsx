import { useEffect, useRef } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import useCountdown from '../../hooks/useCountdown';
import useStatusAnnouncer from '../../hooks/useStatusAnnouncer';
import { MILESTONES } from '../../hooks/countdownLogic';
import { DISPLAY } from './extraStyles';
import './Countdown.css';

const STAGE_UI = {
  calm: { icon: 'clock', text: 'Chỗ của bạn đang được giữ', tone: 'text-ink-800' },
  notice: { icon: 'info', text: 'Còn dưới 5 phút', tone: 'text-info-800' },
  attention: { icon: 'alert', text: 'Sắp hết giờ', tone: 'text-warning-800' },
  final: { icon: 'clock', text: 'Dưới 30 giây', tone: 'text-warning-800' },
  expired: { icon: 'ban', text: 'Đã hết thời gian giữ chỗ', tone: 'text-danger-800' },
};

/**
 * Reservation countdown, 5 stages (calm > notice > attention > final > expired), see motion-spec 7.
 * Props: expiresAt (server deadline), serverNow (server time when fetched; offset taken once), onExpire (once; re-fetch, the server decides),
 *  frozen (payment is being confirmed: shows "Đang xác nhận thanh toán", never "Hết giờ"), expiredAction (node, e.g. "Chọn lại" button),
 *  label (default "Thời gian giữ chỗ"), calmText/expiredText (override stage titles, e.g. waitlist offer), className.
 * a11y: digits are aria-hidden; a non-live sentence gives rounded minutes; ONE polite role=status region receives each milestone once per expiresAt.
 */
export default function Countdown({ expiresAt, serverNow, onExpire, frozen = false, expiredAction, label = 'Thời gian giữ chỗ', calmText, expiredText, className }) {
  const { remainingMs, stage, text, srText } = useCountdown({ expiresAt, serverNow, onExpire });
  const { announce } = useStatusAnnouncer();
  const seen = useRef(new Set());
  useEffect(() => { seen.current = new Set(); }, [expiresAt]);
  useEffect(() => {
    if (frozen || !stage || stage === 'calm') return;
    if (seen.current.has(stage)) return;
    seen.current.add(stage);
    announce(MILESTONES[stage]);
  }, [stage, frozen, announce]);

  if (!stage && !frozen) return null; // no expiresAt => no timer (never a made-up deadline)
  const shown = frozen ? 'frozen' : stage;
  const base = frozen ? { icon: 'refresh', text: 'Đang xác nhận thanh toán', tone: 'text-info-800' } : STAGE_UI[stage];
  const ui = (!frozen && stage === 'calm' && calmText) ? { ...base, text: calmText } : (!frozen && stage === 'expired' && expiredText) ? { ...base, text: expiredText } : base;
  return (
    <div className={cx('xd-cd rounded-xl p-4', className)} data-stage={shown} data-testid="countdown">
      <div className="flex items-center gap-3">
        <span className={cx('grid size-10 shrink-0 place-items-center rounded-full bg-white', ui.tone)}>
          {frozen ? <Icon name="refresh" size={22} className="xd-spin" /> : <Icon name={ui.icon} size={22} />}
        </span>
        <div className="min-w-0 flex-1">
          <p className={cx('text-sm font-bold', ui.tone)}>{ui.text}</p>
          {frozen ? <p className="text-sm text-ink-700">Không đóng trang và không thanh toán lại.</p>
            : stage === 'expired' ? <p className="text-sm text-ink-700">Chỗ đã được trả lại. Hãy chọn vé lại.</p>
              : <p className="text-sm text-ink-700">{label}: <span>{srText}</span></p>}
        </div>
        {!frozen && stage !== 'expired' && (
          <span className={cx('xd-cd-digits text-3xl font-bold tabular-nums', DISPLAY, ui.tone)} aria-hidden="true">{text}</span>
        )}
      </div>
      {!frozen && stage === 'final' && (
        <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-white" aria-hidden="true">
          <div className="xd-cd-bar h-full w-full rounded-full bg-warning-600" style={{ transform: `scaleX(${Math.min(1, (remainingMs ?? 0) / 30000)})` }} />
        </div>
      )}
      {!frozen && stage === 'expired' && expiredAction && <div className="mt-3">{expiredAction}</div>}
    </div>
  );
}
