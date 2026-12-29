import { Outlet } from 'react-router-dom';
import { Brand, LegacyFrame, SkipLink } from './shell-parts';
import { Icon } from '../ui';

/**
 * Login/register/recovery: two columns. Form (logo + page content, no primary navigation) on paper at the left; at lg+
 * an event photo under an ink-teal gradient at the right. The page supplies the h1.
 */
export default function AuthShell({ legacy = false, children }) {
  if (legacy) return <LegacyFrame shell="auth">{children}</LegacyFrame>;
  return (
    <div className="grid min-h-dvh bg-surface-muted lg:grid-cols-[minmax(0,1fr)_minmax(0,1.1fr)]">
      <SkipLink />
      <div className="flex flex-col items-center justify-center px-4 py-8 sm:px-8">
        <div className="flex w-full max-w-[26rem] flex-col gap-6">
          <Brand to="/" />
          <main id="main-content" tabIndex={-1} className="outline-none">{children ?? <Outlet />}</main>
          <p className="text-sm text-ink-600">Cần hỗ trợ? Liên hệ ban tổ chức sự kiện của bạn.</p>
        </div>
      </div>
      <aside aria-hidden="true" className="relative isolate hidden overflow-hidden bg-brand-950 lg:grid lg:content-end lg:p-12">
        <img src="/images/auth-side.jpg" alt="" width="960" height="1200" loading="lazy" className="absolute inset-0 -z-20 size-full object-cover" />
        <div className="absolute inset-0 -z-10 bg-gradient-to-b from-brand-950/25 to-brand-950/90 to-[78%]" />
        <div>
          <span className="mb-4 inline-flex items-center gap-1.5 rounded-full border border-white/40 bg-white/15 py-0.5 pl-2 pr-2.5 text-xs font-semibold text-white"><Icon name="ticket" size={14} />Vé điện tử có mã QR</span>
          <p className="font-display max-w-[18ch] text-[2.1rem] font-semibold leading-[2.6rem] text-white">Mọi tấm vé của bạn, một nơi duy nhất.</p>
          <p className="mt-3 max-w-[30rem] text-brand-100">Sài Gòn Jazz Under The Stars · Công viên Văn hóa Bến Nhà Rồng, TP. Hồ Chí Minh</p>
        </div>
      </aside>
    </div>
  );
}
