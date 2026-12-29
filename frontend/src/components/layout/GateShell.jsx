import { Outlet } from 'react-router-dom';
import { Brand, LegacyFrame, SkipLink } from './shell-parts';
import { Icon } from '../ui';
import { cx } from '../ui/cx';

// Status pills sit on the dark gate surface: tinted ground + 1.5px border + light text (contrast in tests/design.test.mjs).
const STATUS_TONE = {
  ok: 'border-[#2e9e5a] bg-[#0f3b22] text-[#c7f2d6]',
  warn: 'border-accent-400 bg-[#3a2c07] text-accent-100',
  bad: 'border-[#e0645a] bg-[#3b1410] text-[#ffd9d5]',
  idle: 'border-[#4f6674] bg-[#1c2a33] text-[#dbe6eb]',
};

/**
 * Gate (check-in) shell: dark, mobile-first, full height, status pills on top, large result area, sticky bottom action bar.
 * statusItems: [{ key, icon, label, tone: ok|warn|bad|idle }] - connection, offline, queue, device/event.
 * actions: nodes rendered in the bottom bar; use <Button size="xl"> so every target is >= 44px (56px default here).
 */
export default function GateShell({ legacy = false, deviceLabel, statusItems = [], actions, children }) {
  if (legacy) return <LegacyFrame shell="gate">{children}</LegacyFrame>;
  return (
    <div className="flex min-h-dvh flex-col bg-gate-bg text-gate-text">
      <SkipLink />
      <header className="border-b border-gate-line bg-gate-raised px-4 pt-[env(safe-area-inset-top)]">
        <div className="mx-auto flex max-w-3xl flex-col py-2">
          <Brand to="/checkin" dark compact suffix="Cổng" />
          {deviceLabel && <p className="-mt-1.5 min-w-0 truncate pl-[2.625rem] text-xs text-gate-muted">{deviceLabel}</p>}
        </div>
        {statusItems.length > 0 && (
          <ul aria-label="Trạng thái thiết bị" className="mx-auto flex max-w-3xl flex-wrap gap-2 pb-3">
            {statusItems.map((s) => (
              <li key={s.key} className={cx('inline-flex min-h-8 items-center gap-1.5 rounded-full border-[1.5px] px-3 text-[0.8125rem] font-bold', STATUS_TONE[s.tone ?? 'idle'])}><Icon name={s.icon} size={16} />{s.label}</li>
            ))}
          </ul>
        )}
      </header>
      <main id="main-content" tabIndex={-1} className="mx-auto w-full max-w-3xl flex-1 px-4 py-5 outline-none">{children ?? <Outlet />}</main>
      {actions && (
        <div className="sticky bottom-0 border-t border-gate-line bg-gate-raised px-4 pb-[calc(0.75rem+env(safe-area-inset-bottom))] pt-3">
          <div className="mx-auto flex max-w-3xl gap-3 [&>*]:min-h-14 [&>*]:min-w-0 [&>*]:flex-1 [&>*]:rounded-2xl">{actions}</div>
        </div>
      )}
    </div>
  );
}
