import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { userService } from '../../services/userService';
import { Alert, Button, Icon, Input } from '../../components/ui';
import { FailureAlert, FormTitle } from './authCommon';
import { isEmail, toFailure, useCooldown } from './authLogic';

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState('');
  const [error, setError] = useState('');
  const [failure, setFailure] = useState(null);
  const [busy, setBusy] = useState(false);
  const [sentTo, setSentTo] = useState('');
  const [cooldown, setCooldown] = useCooldown();
  const ref = useRef(null);

  const submit = async (e) => {
    e.preventDefault();
    setFailure(null);
    if (!isEmail(email)) { setError('Nhập email hợp lệ, ví dụ ten@congty.vn.'); ref.current?.focus(); return; }
    setError('');
    setBusy(true);
    try {
      await userService.forgotPassword(email.trim());
      setSentTo(email.trim());
      setCooldown(30);
    } catch (err) {
      const f = toFailure(err, { 400: 'Email chưa hợp lệ.' });
      setFailure(f);
      if (f.status === 429) setCooldown(f.retryAfter || 30);
    } finally {
      setBusy(false);
    }
  };

  if (sentTo) {
    return (
      <div className="flex flex-col gap-5" role="status">
        <span className="grid size-12 place-items-center rounded-full bg-brand-50 text-brand-700"><Icon name="info" size={26} /></span>
        <FormTitle title="Kiểm tra hộp thư" description={`Nếu ${sentTo} có tài khoản, chúng tôi đã gửi hướng dẫn đặt lại mật khẩu. Liên kết có hiệu lực trong thời gian ngắn và chỉ dùng được một lần.`} />
        <Alert tone="info">Không thấy email? Kiểm tra thư rác, hoặc gửi lại sau khi đếm ngược kết thúc.</Alert>
        <FailureAlert failure={failure} cooldown={cooldown} />
        <Button variant="secondary" fullWidth loading={busy} loadingLabel="Đang gửi…" disabled={cooldown > 0} onClick={submit}>{cooldown > 0 ? `Gửi lại sau ${cooldown}s` : 'Gửi lại email'}</Button>
        <Link to="/login" className="inline-flex min-h-11 items-center justify-center text-sm font-semibold text-brand-700 hover:underline">Quay lại đăng nhập</Link>
      </div>
    );
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <FormTitle title="Quên mật khẩu" description="Nhập email đăng ký. Chúng tôi sẽ gửi liên kết để bạn đặt mật khẩu mới. Cách này cũng mở khóa tài khoản bị khóa do đăng nhập sai." />
      <FailureAlert failure={failure} cooldown={cooldown} />
      <Input ref={ref} label="Email" name="email" type="email" inputMode="email" autoComplete="username" autoCapitalize="none" spellCheck={false}
        value={email} onChange={(e) => setEmail(e.target.value)} error={error} required leadingIcon="user" />
      <Button type="submit" size="lg" fullWidth loading={busy} loadingLabel="Đang gửi…" disabled={cooldown > 0}>{cooldown > 0 ? `Thử lại sau ${cooldown}s` : 'Gửi hướng dẫn'}</Button>
      <p className="text-center text-sm"><Link to="/login" className="inline-flex min-h-11 items-center font-semibold text-brand-700 hover:underline">Quay lại đăng nhập</Link></p>
    </form>
  );
}
