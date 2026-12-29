import { Link, useLocation } from 'react-router-dom';
import { Alert } from '../../components/ui';

/**
 * AUTH-07: shown by any screen whose request ended in 401 after the refresh attempt failed (the axios interceptor has
 * already cleared the session). Sends the user to /login and brings them back to the same path afterwards.
 */
export default function SessionExpiredGate({ className }) {
  const location = useLocation();
  const from = location.pathname + location.search;
  return (
    <Alert tone="warning" title="Phiên đăng nhập đã hết hạn" className={className}
      action={<Link to="/login" state={{ from, reason: 'expired' }} className="inline-flex min-h-11 shrink-0 items-center rounded-md px-3 text-sm font-semibold text-brand-800 underline">Đăng nhập lại</Link>}>
      Vì lý do bảo mật, bạn cần đăng nhập lại. Dữ liệu chưa lưu có thể không còn.
    </Alert>
  );
}
