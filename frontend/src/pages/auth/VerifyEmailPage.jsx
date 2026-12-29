import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { authService } from '../../services/authService';
import { userService } from '../../services/userService';
import { Alert, Button, Icon, Skeleton } from '../../components/ui';
import { FormTitle } from './authCommon';
import { toFailure } from './authLogic';
import { useResendVerification } from './authLogic';

export default function VerifyEmailPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const { isAuthenticated, user, login } = useAuth();
  const [token] = useState(() => new URLSearchParams(location.search).get('token') || '');
  const [state, setState] = useState(token ? { status: 'loading' } : { status: 'error', failure: { text: 'Liên kết thiếu mã xác thực.', status: null } });
  const resend = useResendVerification();
  const attempted = useRef(null);

  useEffect(() => {
    // The token is single-use: exactly one request per token (StrictMode mounts effects twice in dev).
    if (!token || attempted.current === token) return;
    attempted.current = token;
    navigate({ pathname: location.pathname, hash: location.hash }, { replace: true }); // remove the token from the address bar
    (async () => {
      try {
        await userService.verifyEmail(token);
        setState({ status: 'success' });
        // email_verified lives in the JWT claims: refresh so purchase gates open without signing in again.
        if (localStorage.getItem('refresh_token')) {
          try {
            const { user: fresh, accessToken, refreshToken } = await authService.refreshWithProfile();
            if (fresh) login(fresh, accessToken, refreshToken);
          } catch { /* the user can sign in again; the email is verified either way */ }
        }
      } catch (err) {
        setState({ status: 'error', failure: toFailure(err, { 400: 'Liên kết xác minh không hợp lệ, đã hết hạn hoặc đã được dùng.' }) });
      }
    })();
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  if (state.status === 'loading') {
    return <div role="status" className="flex flex-col gap-4"><FormTitle title="Đang xác minh email…" description="Vui lòng đợi trong giây lát." /><Skeleton lines={3} label="Đang xác minh email" /></div>;
  }

  if (state.status === 'success') {
    return (
      <div className="flex flex-col gap-5" role="status">
        <span className="grid size-12 place-items-center rounded-full bg-success-50 text-success-700"><Icon name="check" size={26} /></span>
        <FormTitle title="Email đã được xác minh" description="Tài khoản của bạn đã sẵn sàng để giữ vé và vào danh sách chờ." />
        {isAuthenticated
          ? <Button size="lg" fullWidth iconRight="arrowRight" onClick={() => navigate('/events')}>Khám phá sự kiện</Button>
          : <Button size="lg" fullWidth onClick={() => navigate('/login')}>Đăng nhập</Button>}
      </div>
    );
  }

  const { failure } = state;
  return (
    <div className="flex flex-col gap-5">
      <FormTitle title="Không xác minh được email" description={failure.text} />
      {failure.serverMessage && <p className="text-xs text-ink-600">Máy chủ trả về ({failure.status}): {failure.serverMessage}</p>}
      {isAuthenticated ? (
        <>
          <Alert tone="info">Gửi lại email xác minh tới <strong className="break-words">{user?.email}</strong> để nhận liên kết mới.</Alert>
          <div aria-live="polite">
            {resend.sent && <Alert tone="success">Đã gửi email xác minh mới. Hãy kiểm tra hộp thư.</Alert>}
            {resend.failure && <Alert tone="danger">{resend.failure.text}{resend.failure.serverMessage ? ` (${resend.failure.serverMessage})` : ''}</Alert>}
          </div>
          <Button size="lg" fullWidth loading={resend.busy} loadingLabel="Đang gửi…" disabled={resend.cooldown > 0} onClick={resend.resend}>{resend.cooldown > 0 ? `Gửi lại sau ${resend.cooldown}s` : 'Gửi lại email xác minh'}</Button>
        </>
      ) : (
        <Button size="lg" fullWidth onClick={() => navigate('/login', { state: { from: '/me/profile' } })}>Đăng nhập để gửi lại liên kết</Button>
      )}
      <Link to="/" className="inline-flex min-h-11 items-center justify-center text-sm font-semibold text-brand-700 hover:underline">Về trang chủ</Link>
    </div>
  );
}
