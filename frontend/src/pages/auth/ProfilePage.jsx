import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { userService } from '../../services/userService';
import { authService } from '../../services/authService';
import { useSignOut } from '../../components/layout/useSignOut';
import { Avatar } from '../../components/layout/shell-parts';
import { Alert, Badge, Button, Card, CardHeader, ErrorState, KeyValueList, PageHeader, Skeleton } from '../../components/ui';
import { toFailure } from './authLogic';
import VerifyEmailGate from './VerifyEmailGate';
import SessionExpiredGate from './SessionExpiredGate';

const ROLE_LABEL = { USER: 'Người mua vé', CUSTOMER: 'Người mua vé', ORGANIZER: 'Nhà tổ chức', ADMIN: 'Quản trị viên' };
const STATUS = { ACTIVE: ['success', 'check', 'Đang hoạt động'], LOCKED: ['danger', 'lock', 'Đã bị khóa'], DISABLED: ['neutral', 'ban', 'Đã vô hiệu hóa'] };

function roleBadges(roles = []) {
  const list = roles.map((r) => String(r).replace(/^ROLE_/, ''));
  return list.length ? list.map((r) => <Badge key={r} tone={r === 'ADMIN' ? 'warning' : 'brand'} icon={r === 'ADMIN' ? 'shield' : 'user'}>{ROLE_LABEL[r] || r}</Badge>) : null;
}

export default function ProfilePage() {
  const { user: cached, login } = useAuth();
  const [profile, setProfile] = useState(null);
  const [state, setState] = useState('loading'); // loading | ready | error | expired
  const [failure, setFailure] = useState(null);
  const [signingOut, signOut] = useSignOut();
  const [session, setSession] = useState({ busy: false, ok: false, failure: null });

  const fetchProfile = useCallback(() => userService.getProfile().then((data) => {
    setProfile(data);
    setState('ready');
  }, (err) => {
    const f = toFailure(err, { 403: 'Tài khoản hiện không được phép xem hồ sơ.' });
    setFailure(f);
    setState(f.status === 401 ? 'expired' : 'error');
  }), []);
  useEffect(() => { void fetchProfile(); }, [fetchProfile]);
  const load = () => { setState('loading'); return fetchProfile(); };

  const refreshSession = async () => {
    setSession({ busy: true, ok: false, failure: null });
    try {
      const { user, accessToken, refreshToken } = await authService.refreshWithProfile();
      if (user) { login(user, accessToken, refreshToken); setProfile(user); }
      setSession({ busy: false, ok: true, failure: null });
    } catch (err) {
      setSession({ busy: false, ok: false, failure: toFailure(err) });
    }
  };

  const header = <PageHeader title="Hồ sơ của tôi" description="Thông tin tài khoản và bảo mật phiên đăng nhập." />;

  if (state === 'loading' && !profile) {
    return <div className="mx-auto max-w-3xl">{header}<Card><Skeleton lines={5} label="Đang tải hồ sơ" /></Card></div>;
  }
  if (state === 'expired') return <div className="mx-auto max-w-3xl">{header}<SessionExpiredGate /></div>;
  if (state === 'error' && !profile) {
    return <div className="mx-auto max-w-3xl">{header}<ErrorState title="Không tải được hồ sơ" description={failure?.text} onRetry={load} /></div>;
  }

  const me = profile || cached || {};
  const status = STATUS[me.status];
  const items = [
    { label: 'Họ và tên', value: me.fullName },
    { label: 'Email', value: me.email },
    { label: 'Trạng thái tài khoản', value: status ? <Badge tone={status[0]} icon={status[1]}>{status[2]}</Badge> : me.status },
    { label: 'Email đã xác minh', value: me.emailVerified ? <Badge tone="success" icon="check">Đã xác minh</Badge> : <Badge tone="warning" icon="alert">Chưa xác minh</Badge> },
    { label: 'Vai trò', value: <span className="flex flex-wrap gap-1.5">{roleBadges(me.roles) || '–'}</span> },
  ];

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-5">
      {header}
      {state === 'error' && <Alert tone="warning" title="Đang hiển thị dữ liệu đã lưu" action={<Button size="sm" variant="secondary" onClick={load}>Tải lại</Button>}>{failure?.text} Thông tin có thể chưa mới nhất.</Alert>}
      {me.emailVerified === false && <VerifyEmailGate action="giữ vé hoặc vào danh sách chờ" onVerified={load} />}

      <Card>
        <div className="mb-5 flex items-center gap-4">
          <Avatar user={me} size={56} />
          <div className="min-w-0">
            <p className="truncate text-lg font-semibold text-ink-950">{me.fullName || 'Người dùng'}</p>
            <p className="truncate text-sm text-ink-600">{me.email}</p>
          </div>
        </div>
        <KeyValueList items={items} layout="inline" />
      </Card>

      <Card>
        <CardHeader title="Bảo mật" description="Quản lý mật khẩu và phiên đăng nhập trên thiết bị này." />
        <ul className="divide-y divide-ink-100">
          <li className="flex flex-col items-start justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0 flex-1"><p className="text-sm font-semibold text-ink-900">Mật khẩu</p><p className="text-sm text-ink-600">Chưa có chức năng đổi mật khẩu khi đang đăng nhập. Dùng liên kết đặt lại qua email.</p></div>
            <Link to="/forgot-password" className="inline-flex min-h-11 items-center rounded-md border-[1.5px] border-ink-300 px-4 text-sm font-semibold text-ink-900 hover:bg-ink-50">Đặt lại mật khẩu</Link>
          </li>
          <li className="flex flex-col items-start justify-between gap-3 py-3 sm:flex-row sm:items-center">
            <div className="min-w-0 flex-1"><p className="text-sm font-semibold text-ink-900">Làm mới phiên</p><p className="text-sm text-ink-600">Lấy lại quyền và trạng thái xác minh email mới nhất từ máy chủ.</p></div>
            <Button variant="secondary" icon="refresh" loading={session.busy} loadingLabel="Đang làm mới…" onClick={refreshSession}>Làm mới phiên</Button>
          </li>
        </ul>
        <div aria-live="polite" className="mt-2 text-sm">
          {session.ok && <p className="font-semibold text-success-800">Đã làm mới phiên đăng nhập.</p>}
          {session.failure && <p className="font-semibold text-danger-800">{session.failure.text}</p>}
        </div>
      </Card>

      <Card>
        <CardHeader title="Chỉnh sửa thông tin" />
        <Alert tone="info" title="Chưa hỗ trợ sửa họ tên">Máy chủ chưa có chức năng cập nhật hồ sơ (GAP-PROFILE-EDIT). Họ tên và email hiện chỉ đọc.</Alert>
      </Card>

      <div><Button variant="danger" icon="logout" loading={signingOut} loadingLabel="Đang đăng xuất…" onClick={signOut}>Đăng xuất</Button></div>
    </div>
  );
}
