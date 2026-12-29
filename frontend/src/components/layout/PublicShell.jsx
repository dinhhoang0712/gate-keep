import { useState } from 'react';
import { Outlet } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { IconButton } from '../ui';
import { navigationFor } from './navigation';
import { AccountArea, Brand, HeaderSearch, LegacyFrame, NavList, SiteFooter, SkipLink } from './shell-parts';

/** Public site: white blurred sticky header (logo, nav, search, account) + dark ink footer. `legacy` wraps pages that still draw their own chrome. */
export default function PublicShell({ legacy = false, user: userProp, children }) {
  const { user: authUser } = useAuth();
  const user = userProp !== undefined ? userProp : authUser;
  const [searchOpen, setSearchOpen] = useState(false);
  if (legacy) return <LegacyFrame shell="public">{children}</LegacyFrame>;
  const items = navigationFor(user ? 'customer' : 'public', user).filter((i) => i.to !== '/profile');
  return (
    <div className="flex min-h-dvh flex-col bg-surface-muted">
      <SkipLink />
      <header className="sticky top-0 z-30 border-b border-ink-200 bg-surface/92 backdrop-blur">
        <div className="mx-auto flex min-h-15 max-w-7xl items-center gap-2 px-4 sm:gap-6 sm:px-6 md:min-h-17 lg:px-8">
          <Brand to="/" compact />
          <nav aria-label="Điều hướng chính" className="hidden md:block"><NavList items={items} orientation="horizontal" variant="top" /></nav>
          <HeaderSearch className="ml-auto hidden max-w-[26rem] flex-1 md:block" />
          <div className="ml-auto flex items-center gap-1 md:ml-0">
            <IconButton icon="search" label="Mở ô tìm kiếm" className="md:hidden" aria-expanded={searchOpen} onClick={() => setSearchOpen((v) => !v)} />
            <AccountArea user={user} compact />
          </div>
        </div>
        {searchOpen && <div className="border-t border-ink-100 px-4 py-2 md:hidden"><HeaderSearch /></div>}
        <nav aria-label="Điều hướng trên điện thoại" className="scroll-x border-t border-ink-100 px-3 py-1 md:hidden"><NavList items={items} orientation="horizontal" variant="top" /></nav>
      </header>
      <main id="main-content" tabIndex={-1} className="mx-auto min-h-[70vh] w-full max-w-7xl flex-1 px-4 py-6 outline-none sm:px-6 lg:px-8">{children ?? <Outlet />}</main>
      <SiteFooter user={user} />
    </div>
  );
}
