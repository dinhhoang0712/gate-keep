import { Link, useLocation } from "react-router-dom";
import { useState } from 'react';
import { useAuth } from "../../contexts/useAuth";
import { canManageEvents, hasRole } from "../../utils/permissions";
import { userService } from '../../services/userService';
import { Brand } from "./shell-parts";
import { LoadingOverlay, LoadingSpinner } from '../common/Loading';

export default function Header({ onSearch }) {
  const { user, logout } = useAuth();
  const [signingOut, setSigningOut] = useState(false);
  const location = useLocation();

  const isAdmin = hasRole(user, 'ADMIN');
  const canManage = canManageEvents(user);

  const handleLogout = async () => {
    if (signingOut) return;
    setSigningOut(true);
    try { await userService.logout(); }
    catch { /* Local sign-out must still finish when the server is unavailable. */ }
    finally {
      logout();
      // A document navigation prevents protected-route redirects racing sign-out.
      window.location.replace(sessionStorage.getItem('logout_notice') ? '/login' : '/');
    }
  };

  // Helper kiểm tra active tab
  const isActive = (path) => location.pathname === path || location.pathname.startsWith(`${path}/`);
  const navigation = [
    { path: '/home', label: 'Trang chủ' },
    { path: '/checkin', label: 'Soát vé' },
    ...(canManage ? [{ path: '/manage', label: 'Quản lý sự kiện' }] : []),
    ...(isAdmin ? [{ path: '/admin', label: 'Quản trị hệ thống' }] : []),
    ...(user ? [{ path: '/my-tickets', label: 'Vé của tôi' }] : []),
  ];
  const renderNavigation = () => navigation.map(({ path, label }) => (
    <Link key={path} to={path} aria-current={isActive(path) ? 'page' : undefined}
      className={`relative py-2 transition-colors ${isActive(path) ? 'text-brand-700' : 'text-ink-600 hover:text-ink-900'}`}>
      {label}
      {isActive(path) && <span className="absolute bottom-0 left-0 right-0 h-[3px] bg-brand-600 rounded-full" />}
    </Link>
  ));

  return (
      <header className="font-sans text-base leading-normal bg-surface/92 backdrop-blur border-b border-ink-200 sticky top-0 z-50">
        {signingOut && (
          <LoadingOverlay
            message="Đang đăng xuất..."
            subtext="Đang hoàn tất phiên làm việc, vui lòng đợi..."
          />
        )}
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 min-h-20 py-3 flex flex-wrap md:flex-nowrap gap-x-4 gap-y-3 items-center justify-between">
          {/* Brand Logo & Navigation */}
          <div className="flex min-w-0 md:flex-1 flex-wrap md:flex-nowrap items-center gap-x-6 gap-y-3">
            <Brand to="/home" compact />

            <nav aria-label="Điều hướng chính" className="hidden md:flex min-w-0 items-center gap-x-3 xl:gap-x-5 overflow-x-auto whitespace-nowrap text-sm xl:text-[15px] font-semibold [&>a]:shrink-0">
              {renderNavigation()}
            </nav>
          </div>

          {/* Controls */}
          <div className="flex shrink-0 items-center gap-2 xl:gap-4">
            <button
                aria-label="Tìm kiếm"
                onClick={onSearch}
                className="p-2 text-ink-500 hover:text-ink-900 transition-colors rounded-full hover:bg-ink-100"
                type="button"
            >
              <svg className="w-5 h-5 stroke-[2.2]" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path d="M21 21l-4.35-4.35m1.85-5.15a7 7 0 11-14 0 7 7 0 0114 0z" strokeLinecap="round" strokeLinejoin="round"></path>
              </svg>
            </button>

            {/* Tab Profile */}
            {user ? <><Link
                to="/profile"
                className="flex items-center space-x-2 py-1.5 px-3 rounded-full hover:bg-ink-100 transition-colors border border-ink-200"
            >
              <div className="w-7 h-7 shrink-0 rounded-full bg-accent-100 text-accent-700 border border-accent-200 flex items-center justify-center font-bold text-xs">
                {user?.fullName
                    ? user.fullName.charAt(0).toUpperCase()
                    : user?.email
                        ? user.email.charAt(0).toUpperCase()
                        : "U"}
              </div>
              <span className="text-sm font-semibold text-ink-800 max-w-[80px] xl:max-w-[120px] truncate">
              {user?.fullName || user?.email || "Tài khoản"}
            </span>
            </Link>

            {/* Nút Đăng xuất */}
            <button
                onClick={handleLogout}
                disabled={signingOut}
                className="inline-flex shrink-0 items-center whitespace-nowrap space-x-1.5 px-3 xl:px-4 py-2 text-sm font-semibold text-danger-600 hover:text-danger-800 hover:bg-danger-50 border border-danger-200 rounded-full transition-all disabled:opacity-70"
                type="button"
            >
              {signingOut ? (
                <>
                  <LoadingSpinner size="sm" color="rose" />
                  <span>Đang đăng xuất...</span>
                </>
              ) : (
                <>
                  <svg className="w-4 h-4 stroke-[2]" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                    <path d="M15.75 9V5.25A2.25 2.25 0 0013.5 3h-6a2.25 2.25 0 00-2.25 2.25v13.5A2.25 2.25 0 007.5 21h6a2.25 2.25 0 002.25-2.25V15M12 9l3 3m0 0l-3 3m3-3H2.25" strokeLinecap="round" strokeLinejoin="round"></path>
                  </svg>
                  <span>Đăng xuất</span>
                </>
              )}
            </button></> : <><Link to="/login" className="text-sm font-semibold text-brand-700">Đăng nhập</Link><Link to="/register" className="text-sm font-semibold text-brand-700">Đăng ký</Link></>}
          </div>
          <nav aria-label="Điều hướng trên điện thoại" className="flex w-full items-center gap-5 overflow-x-auto whitespace-nowrap text-sm font-semibold md:hidden [&>a]:shrink-0">
            {renderNavigation()}
          </nav>
        </div>
      </header>
  );
}
