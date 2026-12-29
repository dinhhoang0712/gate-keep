import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { userService } from '../../services/userService';
import { Alert, Button } from '../../components/ui';
import { FailureAlert, FormTitle, PasswordField, PasswordRules } from './authCommon';
import { codePointLength, toFailure } from './authLogic';

export default function ResetPasswordPage() {
  const location = useLocation();
  const navigate = useNavigate();
  // The single-use token is read once, then removed from the address bar so it is not kept in history or shared.
  const [token] = useState(() => new URLSearchParams(location.search).get('token') || '');
  useEffect(() => {
    if (location.search) navigate({ pathname: location.pathname, hash: location.hash }, { replace: true });
  }, []); // eslint-disable-line react-hooks/exhaustive-deps
  const [pw, setPw] = useState('');
  const [confirm, setConfirm] = useState('');
  const [errors, setErrors] = useState({});
  const [failure, setFailure] = useState(null);
  const [busy, setBusy] = useState(false);
  const pwRef = useRef(null);
  const confirmRef = useRef(null);

  if (!token) {
    return (
      <div className="flex flex-col gap-5">
        <FormTitle title="Liên kết không hợp lệ" description="Liên kết đặt lại mật khẩu bị thiếu mã xác thực. Hãy yêu cầu một liên kết mới." />
        <Alert tone="danger" title="Thiếu mã xác thực">Mở liên kết trong email gần nhất, hoặc yêu cầu gửi lại.</Alert>
        <Button fullWidth size="lg" onClick={() => navigate('/forgot-password')}>Yêu cầu liên kết mới</Button>
      </div>
    );
  }

  const submit = async (e) => {
    e.preventDefault();
    const len = codePointLength(pw);
    const next = {};
    if (len < 8 || len > 128) next.pw = 'Mật khẩu mới cần từ 8 đến 128 ký tự.';
    if (confirm !== pw) next.confirm = 'Mật khẩu nhập lại chưa khớp.';
    setErrors(next);
    setFailure(null);
    if (next.pw) return pwRef.current?.focus();
    if (next.confirm) return confirmRef.current?.focus();
    setBusy(true);
    try {
      await userService.resetPassword({ token, newPassword: pw });
      navigate('/login', { replace: true, state: { message: 'Đã đặt lại mật khẩu. Hãy đăng nhập bằng mật khẩu mới. Nếu tài khoản từng bị khóa do đăng nhập sai, bạn có thể thử lại ngay.' } });
    } catch (err) {
      setFailure(toFailure(err, { 400: 'Liên kết đặt lại mật khẩu không hợp lệ, đã hết hạn hoặc đã được dùng.' }));
    } finally {
      setBusy(false);
    }
  };

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <FormTitle title="Đặt mật khẩu mới" description="Chọn mật khẩu mới cho tài khoản của bạn." />
      <FailureAlert failure={failure}>
        {failure?.status === 400 && <p className="mt-2"><Link to="/forgot-password" className="font-semibold text-brand-800 underline">Yêu cầu liên kết mới</Link></p>}
      </FailureAlert>
      <PasswordField inputRef={pwRef} label="Mật khẩu mới" name="new-password" autoComplete="new-password" value={pw} onChange={(e) => setPw(e.target.value)} error={errors.pw} />
      <PasswordRules value={pw} />
      <PasswordField inputRef={confirmRef} label="Nhập lại mật khẩu mới" name="confirm-password" autoComplete="new-password" value={confirm} onChange={(e) => setConfirm(e.target.value)} error={errors.confirm} />
      <Button type="submit" size="lg" fullWidth loading={busy} loadingLabel="Đang lưu…">Đặt lại mật khẩu</Button>
    </form>
  );
}
