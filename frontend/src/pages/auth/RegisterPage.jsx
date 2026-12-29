import { useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { authService } from '../../services/authService';
import { Alert, Button, Input, Icon } from '../../components/ui';
import { FailureAlert, FormTitle, PasswordField, PasswordRules } from './authCommon';
import { codePointLength, isEmail, safeDestination, toFailure, useCooldown } from './authLogic';

export default function RegisterPage() {
  const { login, isAuthenticated } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = location.state?.from;
  const [form, setForm] = useState({ fullName: '', email: '', password: '', confirm: '' });
  const [errors, setErrors] = useState({});
  const [failure, setFailure] = useState(null);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(null); // { email, signedIn }
  const [cooldown, setCooldown] = useCooldown();
  const fullNameRef = useRef(null);
  const emailRef = useRef(null);
  const passwordRef = useRef(null);
  const confirmRef = useRef(null);
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  const submit = async (e) => {
    e.preventDefault();
    const name = form.fullName.trim();
    const next = {};
    const nameLen = codePointLength(name);
    if (nameLen < 1 || nameLen > 120) next.fullName = 'Họ và tên cần từ 1 đến 120 ký tự.';
    if (!isEmail(form.email)) next.email = 'Nhập email hợp lệ, ví dụ ten@congty.vn.';
    const pwLen = codePointLength(form.password);
    if (pwLen < 8 || pwLen > 128) next.password = 'Mật khẩu cần từ 8 đến 128 ký tự.';
    if (form.confirm !== form.password) next.confirm = 'Mật khẩu nhập lại chưa khớp.';
    setErrors(next);
    setFailure(null);
    const firstBad = ['fullName', 'email', 'password', 'confirm'].find((k) => next[k]);
    const refs = { fullName: fullNameRef, email: emailRef, password: passwordRef, confirm: confirmRef };
    if (firstBad) return refs[firstBad].current?.focus();
    setBusy(true);
    const email = form.email.trim();
    try {
      await authService.register({ email, password: form.password, fullName: name });
    } catch (err) {
      const f = toFailure(err, { 400: 'Thông tin đăng ký chưa hợp lệ. Kiểm tra email, họ tên và mật khẩu.', 409: 'Email này đã được đăng ký. Hãy đăng nhập hoặc dùng email khác.' });
      setFailure(f);
      if (f.status === 409) setErrors({ email: 'Email này đã được đăng ký.' });
      if (f.status === 429) setCooldown(f.retryAfter || 30);
      setBusy(false);
      return;
    }
    try {
      const { user, accessToken, refreshToken } = await authService.loginWithProfile({ email, password: form.password });
      login(user, accessToken, refreshToken);
      setDone({ email, signedIn: true });
    } catch {
      // Account exists; sign-in must be done by hand (e.g. backend rate limit). Say so instead of hiding it.
      setDone({ email, signedIn: false });
    } finally {
      setBusy(false);
    }
  };

  if (done) {
    return (
      <div className="flex flex-col gap-5" role="status">
        <span className="grid size-12 place-items-center rounded-full bg-success-50 text-success-700"><Icon name="check" size={26} /></span>
        <FormTitle title="Đã tạo tài khoản" description={`Chúng tôi đã gửi email xác minh tới ${done.email}. Hãy mở email và bấm liên kết để kích hoạt việc mua vé.`} />
        <Alert tone="info" title="Cần xác minh email để mua vé">Bạn có thể xem sự kiện ngay, nhưng chỉ giữ vé hoặc vào danh sách chờ được sau khi xác minh email.</Alert>
        {done.signedIn
          ? <Button size="lg" fullWidth iconRight="arrowRight" onClick={() => navigate(safeDestination(from), { replace: true })}>Khám phá sự kiện</Button>
          : <><Alert tone="warning">Chưa tự đăng nhập được. Hãy đăng nhập bằng tài khoản vừa tạo.</Alert><Button size="lg" fullWidth onClick={() => navigate('/login', { state: location.state })}>Đến trang đăng nhập</Button></>}
      </div>
    );
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <FormTitle title="Tạo tài khoản" description="Một tài khoản để mua vé, giữ vé điện tử và vào cổng bằng mã QR." />
      {isAuthenticated && <Alert tone="info">Bạn đang đăng nhập. Tạo tài khoản mới sẽ thay thế phiên hiện tại.</Alert>}
      <FailureAlert failure={failure} cooldown={cooldown} />
      <Input ref={fullNameRef} label="Họ và tên" name="name" autoComplete="name" value={form.fullName} onChange={set('fullName')} error={errors.fullName} required leadingIcon="user" maxLength={200} />
      <Input ref={emailRef} label="Email" name="email" type="email" inputMode="email" autoComplete="email" autoCapitalize="none" spellCheck={false}
        value={form.email} onChange={set('email')} error={errors.email} required help="Dùng email thật: vé và liên kết xác minh được gửi tới đây." />
      <PasswordField inputRef={passwordRef} label="Mật khẩu" name="new-password" autoComplete="new-password" value={form.password} onChange={set('password')} error={errors.password} />
      <PasswordRules value={form.password} />
      <PasswordField inputRef={confirmRef} label="Nhập lại mật khẩu" name="confirm-password" autoComplete="new-password" value={form.confirm} onChange={set('confirm')} error={errors.confirm} />
      <Button type="submit" size="lg" fullWidth loading={busy} loadingLabel="Đang tạo tài khoản…" disabled={cooldown > 0}>{cooldown > 0 ? `Thử lại sau ${cooldown}s` : 'Tạo tài khoản'}</Button>
      <p className="text-center text-sm text-ink-700">Đã có tài khoản? <Link to="/login" state={location.state} className="inline-flex min-h-11 items-center font-semibold text-brand-700 underline-offset-2 hover:underline">Đăng nhập</Link></p>
    </form>
  );
}
