import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { authService } from '../../services/authService';
import { useSignOut } from '../../components/layout/useSignOut';
import { Alert, Button, Input } from '../../components/ui';
import { FailureAlert, FormTitle, PasswordField } from './authCommon';
import { isEmail, safeDestination, toFailure, useCooldown } from './authLogic';

export default function LoginPage() {
  const { login, isAuthenticated, user } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [params] = useSearchParams();
  const [signingOut, signOut] = useSignOut();
  const from = location.state?.from || params.get('from');
  const expired = location.state?.reason === 'expired' || params.get('reason') === 'expired';
  // Notice from the previous screen (password reset) or an unconfirmed local logout. Cleared when the form is submitted.
  const [notice] = useState(() => location.state?.message || sessionStorage.getItem('logout_notice') || '');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({});
  const [failure, setFailure] = useState(null);
  const [busy, setBusy] = useState(false);
  const [cooldown, setCooldown] = useCooldown();
  const emailRef = useRef(null);
  const passwordRef = useRef(null);
  const alertRef = useRef(null);

  useEffect(() => { if (failure) alertRef.current?.focus(); }, [failure]);

  const submit = async (e) => {
    e.preventDefault();
    sessionStorage.removeItem('logout_notice');
    const next = {};
    if (!email.trim()) next.email = 'Nhập email của bạn.';
    else if (!isEmail(email)) next.email = 'Email chưa đúng định dạng, ví dụ ten@congty.vn.';
    if (!password) next.password = 'Nhập mật khẩu.';
    setErrors(next);
    setFailure(null);
    if (next.email) return emailRef.current?.focus();
    if (next.password) return passwordRef.current?.focus();
    setBusy(true);
    try {
      const { user: profile, accessToken, refreshToken } = await authService.loginWithProfile({ email: email.trim(), password });
      login(profile, accessToken, refreshToken);
      navigate(safeDestination(from), { replace: true });
    } catch (err) {
      const f = toFailure(err, { 401: 'Email hoặc mật khẩu không chính xác.', 403: 'Tài khoản không được phép đăng nhập.' });
      setFailure(f);
      if (f.status === 429) setCooldown(f.retryAfter || 30);
    } finally {
      setBusy(false);
    }
  };

  if (isAuthenticated) {
    return (
      <div className="flex flex-col gap-5">
        <FormTitle title="Bạn đã đăng nhập" description={`Đang dùng tài khoản ${user?.email || ''}.`} />
        <Button fullWidth size="lg" onClick={() => navigate(safeDestination(from), { replace: true })} iconRight="arrowRight">Tiếp tục</Button>
        <Button fullWidth variant="secondary" loading={signingOut} loadingLabel="Đang đăng xuất…" onClick={signOut} icon="logout">Đăng xuất để dùng tài khoản khác</Button>
      </div>
    );
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4" aria-describedby={failure ? 'login-error' : undefined}>
      <FormTitle title="Đăng nhập" description="Xem vé, theo dõi đơn hàng và quản lý sự kiện của bạn." />
      {expired && <Alert tone="warning" title="Phiên đăng nhập đã hết hạn">Vì lý do bảo mật, hãy đăng nhập lại để tiếp tục.</Alert>}
      {!expired && from && <Alert tone="info">Đăng nhập để tiếp tục. Bạn sẽ quay lại trang đang xem.</Alert>}
      {notice && <Alert tone="success" title="Thông báo">{notice}</Alert>}
      <div id="login-error" ref={alertRef} tabIndex={-1} className="outline-none empty:hidden">
        <FailureAlert failure={failure} cooldown={cooldown}>
          {failure?.status === 423 && <p className="mt-2"><Link to="/forgot-password" className="font-semibold text-brand-800 underline">Đặt lại mật khẩu để mở khóa</Link> hoặc liên hệ quản trị viên nếu tài khoản bị khóa thủ công.</p>}
          {failure?.offline && <p className="mt-1">Bạn đang ngoại tuyến hoặc máy chủ không phản hồi. Kiểm tra kết nối rồi thử lại.</p>}
        </FailureAlert>
      </div>
      <Input ref={emailRef} label="Email" name="email" type="email" inputMode="email" autoComplete="username" autoCapitalize="none" spellCheck={false}
        value={email} onChange={(e) => setEmail(e.target.value)} error={errors.email} required leadingIcon="user" />
      <PasswordField inputRef={passwordRef} label="Mật khẩu" name="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} error={errors.password} />
      <div className="-mt-1 text-right"><Link to="/forgot-password" className="inline-flex min-h-11 items-center text-sm font-semibold text-brand-700 underline-offset-2 hover:underline">Quên mật khẩu?</Link></div>
      <Button type="submit" size="lg" fullWidth loading={busy} loadingLabel="Đang đăng nhập…" disabled={cooldown > 0}>
        {cooldown > 0 ? `Thử lại sau ${cooldown}s` : 'Đăng nhập'}
      </Button>
      <p className="text-center text-sm text-ink-700">Chưa có tài khoản? <Link to="/register" state={location.state} className="inline-flex min-h-11 items-center font-semibold text-brand-700 underline-offset-2 hover:underline">Tạo tài khoản</Link></p>
    </form>
  );
}
