import { useState } from 'react';
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useSignOut } from './useSignOut';
import { Icon, Button } from '../ui';
import { cx } from '../ui/cx';

/** "Giay & Muc" logo mark: a ticket with a tick and a perforated stub line. `light` = white ticket for dark grounds. */
export function BrandMark({ size = 36, light = false }) {
  return (
    <svg width={size} height={size} viewBox="0 0 40 40" fill="none" aria-hidden="true" focusable="false">
      <path fill={light ? '#ffffff' : 'var(--color-brand-600)'} fillRule="evenodd" d="M8 7h24a4 4 0 0 1 4 4v4.6a4.4 4.4 0 0 0 0 8.8V29a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4v-4.6a4.4 4.4 0 0 0 0-8.8V11a4 4 0 0 1 4-4z" />
      <path stroke="var(--color-accent-400)" strokeWidth="2.2" strokeLinecap="round" strokeDasharray="0.1 4.2" d="M26 11.5v17" />
      <path stroke={light ? 'var(--color-brand-600)' : '#fff'} strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" d="M11 20.4l3.6 3.6 6.4-7.6" />
    </svg>
  );
}

/** Visible brand = Gate-Keep (shell only). Storage/IndexedDB identifiers are intentionally untouched (DEC-K07). */
export function Brand({ to = '/', dark = false, compact = false, suffix }) {
  return (
    <Link to={to} className="inline-flex min-h-11 items-center gap-2.5 rounded-md" aria-label="Gate-Keep - về trang chính">
      <BrandMark size={compact ? 32 : 36} light={dark} />
      <span className={cx('font-display text-[1.45rem] font-bold leading-none tracking-[-0.02em] [font-variation-settings:"opsz"_48,"SOFT"_100]', dark ? 'text-white' : 'text-ink-950')}>
        Event<span className={dark ? 'text-accent-400' : 'text-brand-600'}>Hub</span>{suffix && <span className="ml-2 text-gate-text">{suffix}</span>}
      </span>
    </Link>
  );
}

export function SkipLink() { return <a href="#main-content" className="skip-link">Bỏ qua đến nội dung chính</a>; }

/** Wrap-don't-rewrite mode: existing pages render their own header/footer, so the shell only adds the landmark + skip link. */
export function LegacyFrame({ shell, children }) {
  return (<><SkipLink /><main id="main-content" tabIndex={-1} data-shell={shell} className="min-h-[70vh] outline-none">{children ?? <Outlet />}</main></>);
}

/** Turmeric initial avatar (accent-100 / accent-700 on accent-200 ring). */
export function Avatar({ user, size = 36 }) {
  const initial = (user?.fullName || user?.email || 'U').trim().charAt(0).toUpperCase();
  return <span aria-hidden="true" style={{ width: size, height: size }} className="grid shrink-0 place-items-center rounded-full border-[1.5px] border-accent-200 bg-accent-100 text-[0.8125rem] font-bold text-accent-700">{initial}</span>;
}

const GHOST_LINK = 'inline-flex min-h-11 items-center rounded-md px-3 text-sm font-semibold text-brand-700 hover:bg-brand-50 hover:text-brand-800';
const PRIMARY_LINK = 'inline-flex min-h-11 items-center rounded-md bg-brand-600 px-4 text-sm font-semibold text-white shadow-[0_1px_0_rgb(255_255_255/0.18)_inset,0_2px_6px_-2px_rgb(12_98_119/0.5)] transition-colors hover:bg-brand-700';

/** Right side of every top bar: account link + sign-out, or the login/register pair for guests. */
export function AccountArea({ user, compact = false }) {
  const [busy, signOut] = useSignOut();
  if (!user) {
    return (<div className="flex items-center gap-1.5"><Link to="/login" className={GHOST_LINK}>Đăng nhập</Link>
      {!compact && <Link to="/register" className={PRIMARY_LINK}>Đăng ký</Link>}
      {compact && <Link to="/register" className={cx(PRIMARY_LINK, 'max-sm:hidden')}>Đăng ký</Link>}</div>);
  }
  return (
    <div className="flex items-center gap-1.5">
      <Link to="/profile" className="flex min-h-11 items-center gap-2 rounded-full border border-ink-200 bg-surface py-1 pl-1 pr-1 transition-colors hover:bg-ink-50 sm:pr-3">
        <Avatar user={user} size={32} />
        <span className="hidden max-w-32 truncate text-sm font-semibold text-ink-800 sm:inline">{user.fullName || user.email || 'Tài khoản'}</span>
        <span className="sr-only sm:hidden">Tài khoản của tôi</span>
      </Link>
      <Button variant="ghost" size="md" onClick={signOut} loading={busy} loadingLabel="Đang đăng xuất" icon="logout" className="text-ink-700"><span className="max-sm:sr-only">Đăng xuất</span></Button>
    </div>
  );
}

/** Header search: submits to /home?q=... (the discovery page owns the query). Mobile shows an icon that opens a row. */
export function HeaderSearch({ className }) {
  const navigate = useNavigate();
  const [q, setQ] = useState('');
  const submit = (e) => { e.preventDefault(); const t = q.trim().slice(0, 100); navigate(t ? `/home?q=${encodeURIComponent(t)}` : '/home'); };
  return (
    <form role="search" onSubmit={submit} className={cx('relative', className)}>
      <Icon name="search" size={18} className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-ink-500" />
      <input type="search" aria-label="Tìm sự kiện hoặc địa điểm" placeholder="Tìm sự kiện hoặc địa điểm" value={q} onChange={(e) => setQ(e.target.value)} maxLength={100}
        className="min-h-[2.875rem] w-full rounded-md border-[1.5px] border-ink-300 bg-surface pl-10 pr-3 text-base text-ink-900 placeholder:text-ink-500 transition-[border-color,box-shadow] duration-150 hover:border-ink-400 focus-visible:border-brand-500 focus-visible:outline-none focus-visible:ring-4 focus-visible:ring-brand-100" />
    </form>
  );
}

const LINK_STYLES = {
  top: (a) => (a ? 'bg-brand-50 text-brand-800' : 'text-ink-700 hover:bg-ink-100 hover:text-ink-950'),
  side: (a) => (a ? 'bg-brand-50 text-brand-800' : 'text-ink-700 hover:bg-ink-100 hover:text-ink-900'),
  dark: (a) => (a ? 'bg-accent-400 font-bold text-ink-950' : 'text-brand-100 hover:bg-white/10 hover:text-white'),
};

/** variant: 'top' (pill row), 'side' (light list, drawer) or 'dark' (ink sidebar: turmeric active item). aria-current comes from NavLink. */
export function NavList({ items, onNavigate, orientation = 'vertical', variant = 'side' }) {
  const grouped = [];
  items.forEach((item) => {
    const last = grouped[grouped.length - 1];
    if (item.group && last?.group === item.group) last.items.push(item);
    else grouped.push({ group: item.group, items: [item] });
  });
  const link = ({ isActive }) => cx('flex min-h-11 items-center gap-3 rounded-md px-3 text-sm font-medium transition-colors duration-150',
    variant === 'top' ? 'whitespace-nowrap' : 'w-full', isActive && variant !== 'dark' && 'font-semibold', LINK_STYLES[variant](isActive));
  const iconTone = (a) => (variant === 'dark' ? (a ? 'text-ink-950' : 'text-brand-200') : (a ? 'text-brand-700' : 'text-ink-500'));
  return (
    <div className={cx(orientation === 'horizontal' ? 'flex items-center gap-1' : 'flex flex-col gap-4')}>
      {grouped.map((g, gi) => (
        <div key={g.group ?? gi} className={cx(orientation === 'horizontal' ? 'flex gap-1' : 'flex flex-col gap-1')}>
          {g.group && orientation !== 'horizontal' && <p className={cx('px-3 pb-0.5 text-[0.6875rem] font-bold uppercase tracking-[0.1em]', variant === 'dark' ? 'text-brand-300' : 'text-ink-500')}>{g.group}</p>}
          {g.items.map((item) => (
            <NavLink key={item.to} to={item.to} end={item.end} onClick={onNavigate} className={link}>
              {({ isActive }) => (<>
                {variant !== 'top' && <Icon name={item.icon} size={20} className={iconTone(isActive)} />}
                <span>{item.label}</span>
                {isActive && <span className="sr-only">(trang hiện tại)</span>}
              </>)}
            </NavLink>
          ))}
        </div>
      ))}
    </div>
  );
}

/** Dark footer shared by the public and customer shells. */
export function SiteFooter({ user }) {
  return (
    <footer className="mt-16 bg-brand-950 text-brand-200">
      <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-x-8 gap-y-4 px-4 py-8 text-sm sm:px-6 lg:px-8">
        <Brand to="/" dark compact />
        <p>Thanh toán thử nghiệm: chưa phát sinh giao dịch thật.</p>
        <nav aria-label="Chân trang" className="flex gap-5">
          {user ? <Link to="/my-tickets" className="font-medium text-white underline underline-offset-4 hover:text-accent-200">Vé của tôi</Link>
            : <><Link to="/login" className="font-medium text-white underline underline-offset-4 hover:text-accent-200">Đăng nhập</Link><Link to="/register" className="font-medium text-white underline underline-offset-4 hover:text-accent-200">Đăng ký</Link></>}
        </nav>
      </div>
    </footer>
  );
}
