import { Link } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { Alert, Button } from '../../components/ui';
import { useRecheckVerification, useResendVerification } from './authLogic';

/**
 * AUTH-06: inline gate shown when GET /api/user/me.emailVerified is false (or a 403 on reserve/waitlist/pay).
 * Reusable by buy/tickets/pub waves: <VerifyEmailGate action="giữ vé" onVerified={reload} />.
 * Renders nothing for a verified or anonymous user unless `force` is set (use after a server 403).
 */
export default function VerifyEmailGate({ action = 'giữ vé hoặc vào danh sách chờ', onVerified, force = false, className }) {
  const { user, isAuthenticated } = useAuth();
  const resend = useResendVerification();
  const check = useRecheckVerification(onVerified);
  if (!isAuthenticated) return null;
  if (user?.emailVerified && !force) return null;
  return (
    <Alert tone="warning" title="Cần xác minh email" className={className} live="status"
      action={null}>
      <p>Bạn cần xác minh <strong className="break-words">{user?.email}</strong> trước khi {action}. Việc xem sự kiện vẫn dùng bình thường.</p>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        <Button size="sm" variant="secondary" loading={resend.busy} loadingLabel="Đang gửi…" disabled={resend.cooldown > 0} onClick={resend.resend}>
          {resend.cooldown > 0 ? `Gửi lại sau ${resend.cooldown}s` : 'Gửi lại email xác minh'}
        </Button>
        <Button size="sm" variant="ghost" loading={check.busy} loadingLabel="Đang kiểm tra…" onClick={check.recheck}>Tôi đã xác minh</Button>
        <Link to="/me/profile" className="inline-flex min-h-9 items-center text-sm font-semibold text-brand-800 underline">Xem hồ sơ</Link>
      </div>
      <div aria-live="polite" className="mt-2 text-sm">
        {resend.sent && <p>Đã gửi email xác minh. Hãy kiểm tra hộp thư (cả thư rác).</p>}
        {resend.failure && <p className="font-semibold text-danger-800">{resend.failure.text}{resend.failure.serverMessage ? ` (${resend.failure.serverMessage})` : ''}</p>}
        {check.stillUnverified && <p>Hệ thống vẫn ghi nhận email chưa được xác minh. Hãy bấm liên kết trong email trước.</p>}
        {check.failure && <p className="font-semibold text-danger-800">{check.failure.text}</p>}
      </div>
    </Alert>
  );
}
