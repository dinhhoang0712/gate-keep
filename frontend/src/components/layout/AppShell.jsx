import { useEffect, useRef, useState } from 'react';
import { NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { Drawer, Icon, IconButton } from '../ui';
import { navigationFor, spacesFor } from './navigation';
import { AccountArea, Avatar, Brand, LegacyFrame, NavList, SiteFooter, SkipLink } from './shell-parts';
import { cx } from '../ui/cx';

const TITLES = { customer: 'Khách hàng', organizer: 'Nhà tổ chức', admin: 'Quản trị' };
const HOME = { customer: '/home', admin: '/admin/users', organizer: '/organizer' };

function SpaceSwitcher({ user, current, onNavigate, dark = false }) {
  const spaces = spacesFor(user);
  if (spaces.length < 2) return null;
  return (
    <nav aria-label="Chuyển không gian làm việc" className="flex flex-wrap gap-1.5">
      {spaces.map((s) => (
        <NavLink key={s.key} to={s.to} onClick={onNavigate} aria-current={s.key === current ? 'true' : undefined}
          className={cx('inline-flex min-h-9 items-center rounded-full border px-3 text-xs font-bold transition-colors',
            s.key === current ? (dark ? 'border-accent-400 bg-accent-400 text-ink-950' : 'border-brand-600 bg-brand-600 text-white')
              : (dark ? 'border-white/25 text-brand-100 hover:bg-white/10 hover:text-white' : 'border-ink-300 bg-surface text-ink-700 hover:bg-ink-50'))}>{s.label}</NavLink>
      ))}
    </nav>
  );
}

/**
 * Compact workspace switcher for the top bar: ONE pill showing the current space that opens a small menu. The three-pill
 * SpaceSwitcher needed ~300px next to the main navigation and, wrapped by flex, overlapped the links on a 1280px content
 * column; this stays about 140px wide at every width.
 */
function SpaceMenu({ user, current }) {
  const spaces = spacesFor(user);
  const [open, setOpen] = useState(false);
  const box = useRef(null);
  useEffect(() => {
    if (!open) return undefined;
    const onDown = (e) => { if (box.current && !box.current.contains(e.target)) setOpen(false); };
    const onKey = (e) => { if (e.key === 'Escape') setOpen(false); };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => { document.removeEventListener('mousedown', onDown); document.removeEventListener('keydown', onKey); };
  }, [open]);
  if (spaces.length < 2) return null;
  const now = spaces.find((s) => s.key === current) || spaces[0];
  return (
    <div ref={box} className="relative shrink-0">
      <button type="button" aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((v) => !v)}
        className="inline-flex min-h-9 items-center gap-1.5 whitespace-nowrap rounded-full border border-brand-600 bg-brand-600 px-3 text-xs font-bold text-white transition-colors hover:bg-brand-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-600">
        {now.label}
        <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className={cx('transition-transform', open && 'rotate-180')}><path d="m6 9 6 6 6-6" /></svg>
      </button>
      {open && (
        <div role="menu" aria-label="Chuyển không gian làm việc" className="absolute right-0 top-full z-40 mt-2 min-w-44 rounded-xl border border-ink-200 bg-surface p-1.5 shadow-lg">
          {spaces.map((s) => (
            <NavLink key={s.key} to={s.to} role="menuitem" onClick={() => setOpen(false)} aria-current={s.key === current ? 'true' : undefined}
              className={cx('flex min-h-10 items-center rounded-lg px-3 text-sm font-semibold whitespace-nowrap transition-colors',
                s.key === current ? 'bg-brand-50 text-brand-700' : 'text-ink-800 hover:bg-ink-50')}>{s.label}</NavLink>
          ))}
        </div>
      )}
    </div>
  );
}

function SidebarFooter({ user, variant }) {
  if (!user) return null;
  return (
    <div className="mt-auto flex items-center gap-3 border-t border-white/10 px-3 pt-4 text-sm">
      <Avatar user={user} size={36} />
      <div className="min-w-0"><p className="truncate font-semibold text-white">{user.fullName || user.email || 'Tài khoản'}</p><p className="text-xs text-brand-200">Chế độ: {TITLES[variant]}</p></div>
    </div>
  );
}

/**
 * Role-aware application shell. variant: 'customer' (top nav + mobile bottom tabs) | 'organizer' | 'admin' (dark ink
 * sidebar at lg+, drawer below). Navigation items are filtered by the signed-in roles (navigation.js); the server stays
 * the authority. `legacy` keeps pages that still draw their own chrome working (landmark + skip link only).
 */
export default function AppShell({ variant = 'customer', legacy = false, user: userProp, children }) {
  const { user: authUser } = useAuth();
  const user = userProp !== undefined ? userProp : authUser;
  const effectiveVariant = variant === 'admin' && Array.isArray(user?.roles)
    && !user.roles.includes('ADMIN') && user.roles.includes('ORGANIZER')
    ? 'organizer'
    : variant;
  const [drawer, setDrawer] = useState(false);
  if (legacy) return <LegacyFrame shell={effectiveVariant}>{children}</LegacyFrame>;
  const items = navigationFor(effectiveVariant, user);
  const sidebar = effectiveVariant !== 'customer';
  const close = () => setDrawer(false);
  const navLabel = `Điều hướng ${TITLES[effectiveVariant].toLowerCase()}`;
  const multiSpace = !sidebar && spacesFor(user).length > 1;
  const header = (
    <header className="sticky top-0 z-30 border-b border-ink-200 bg-surface/92 backdrop-blur">
      <div className={cx('flex min-h-15 items-center justify-between gap-3 px-3 sm:px-6 md:min-h-17', !sidebar && 'mx-auto max-w-7xl lg:px-8')}>
        <div className="flex min-w-0 items-center gap-2 sm:gap-4">
          {sidebar && <IconButton icon="menu" label="Mở menu điều hướng" className="lg:hidden" onClick={() => setDrawer(true)} aria-expanded={drawer} aria-haspopup="dialog" />}
          <div className={cx(sidebar && 'lg:hidden')}><Brand to={HOME[effectiveVariant]} compact /></div>
          <span className={cx('hidden rounded-full border border-ink-200 bg-ink-100 px-2.5 py-0.5 text-xs font-bold text-ink-700 sm:inline', multiSpace && 'md:hidden')}>{TITLES[effectiveVariant]}</span>
          {!sidebar && <nav aria-label="Điều hướng chính" className="ml-2 hidden md:block"><NavList items={items} orientation="horizontal" variant="top" /></nav>}
        </div>
        <div className="flex items-center gap-3">
          {sidebar
            ? <div className="hidden xl:block"><SpaceSwitcher user={user} current={effectiveVariant} /></div>
            : <div className="hidden md:block"><SpaceMenu user={user} current={effectiveVariant} /></div>}
          <AccountArea user={user} compact />
        </div>
      </div>
    </header>
  );
  const main = (
    <main id="main-content" tabIndex={-1} className={cx('min-w-0 flex-1 px-4 py-6 outline-none sm:px-6', sidebar ? 'lg:px-8 lg:py-8' : 'mx-auto w-full max-w-7xl pb-24 md:pb-6 lg:px-8')}>{children ?? <Outlet />}</main>
  );
  if (!sidebar) {
    return (
      <div className="flex min-h-dvh flex-col bg-surface-muted">
        <SkipLink />
        {header}
        {main}
        <div className="max-md:hidden"><SiteFooter user={user} /></div>
        <nav aria-label="Điều hướng trên điện thoại" className="fixed inset-x-0 bottom-0 z-30 border-t border-ink-200 bg-surface pb-[env(safe-area-inset-bottom)] md:hidden">
          <ul className="grid" style={{ gridTemplateColumns: `repeat(${Math.max(items.length, 1)}, minmax(0, 1fr))` }}>
            {items.map((i) => (
              <li key={i.to}><NavLink to={i.to} end={i.end} className={({ isActive }) => cx('flex min-h-14 flex-col items-center justify-center gap-0.5 px-1 text-xs font-semibold', isActive ? 'text-brand-800' : 'text-ink-600')}>
                {({ isActive }) => (<><span className={cx('grid h-7 w-12 place-items-center rounded-full transition-colors', isActive && 'bg-brand-100')}><Icon name={i.icon} size={22} /></span><span>{i.label}</span>{isActive && <span className="sr-only">(trang hiện tại)</span>}</>)}
              </NavLink></li>
            ))}
          </ul>
        </nav>
      </div>
    );
  }
  return (
    <div className="min-h-dvh bg-surface-muted lg:grid lg:grid-cols-[15.5rem_minmax(0,1fr)]">
      <SkipLink />
      <aside className="sticky top-0 hidden h-dvh flex-col gap-6 overflow-y-auto bg-brand-950 px-4 py-5 text-brand-100 lg:flex">
        <div className="px-1"><Brand to={HOME[effectiveVariant]} dark /></div>
        <nav aria-label={navLabel} className="flex flex-col gap-1.5"><NavList items={items} variant="dark" /></nav>
        <div className="border-t border-white/10 pt-4 xl:hidden"><p className="mb-2 px-3 text-[0.6875rem] font-bold uppercase tracking-[0.1em] text-brand-300">Không gian</p><SpaceSwitcher user={user} current={effectiveVariant} dark /></div>
        <SidebarFooter user={user} variant={effectiveVariant} />
      </aside>
      <div className="flex min-w-0 flex-col">
        {header}
        {main}
      </div>
      <Drawer open={drawer} onClose={close} side="left" title="Menu điều hướng">
        <nav aria-label={navLabel}><NavList items={items} onNavigate={close} /></nav>
        <div className="mt-6 border-t border-ink-200 pt-4"><p className="mb-2 text-xs font-bold uppercase tracking-wide text-ink-500">Không gian</p><SpaceSwitcher user={user} current={effectiveVariant} onNavigate={close} /></div>
      </Drawer>
    </div>
  );
}
