import { useState } from 'react';
import { useParams } from 'react-router-dom';
import { Alert, Badge, Button, Card, CardHeader, Checkbox, ChoiceGroup, PageHeader, Skeleton, StatusChip } from '../../components/ui';
import { ConfirmDialog, KeyValueList } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { useAuth } from '../../contexts/useAuth';
import { errorText, usersApi } from './api';
import { ROLE } from './labels';
import { LoadError, Mono } from './common';
import { useRemote } from './hooks';
import { RoleBadges } from './AdminUsers';

const ROLE_ORDER = ['USER', 'ORGANIZER', 'ADMIN'];
const sameSet = (a, b) => a.length === b.length && a.every((x) => b.includes(x));

export default function AdminUserDetail() {
  const { id } = useParams();
  const { user: me } = useAuth();
  const { data: user, loading, error, reload } = useRemote((signal) => usersApi.get(id, signal), [id]);
  const [roles, setRoles] = useState(null);
  const [dialog, setDialog] = useState(null); // 'lock' | 'unlock' | 'roles'
  const [dialogError, setDialogError] = useState('');
  const [notice, setNotice] = useState('');
  const [current, setCurrent] = useState(null);
  const shown = current && current.id === id ? current : user;
  const draft = roles ?? shown?.roles ?? [];
  const self = shown && (shown.id === me?.id || shown.email?.toLowerCase() === me?.email?.toLowerCase());
  const changed = shown ? !sameSet(draft, shown.roles) : false;
  const added = shown ? draft.filter((r) => !shown.roles.includes(r)) : [];
  const removed = shown ? shown.roles.filter((r) => !draft.includes(r)) : [];

  const apply = async (fn, success) => {
    setDialogError('');
    try {
      const result = await fn();
      if (!result || result.id !== id) throw new Error('mismatch');
      setCurrent(result); setRoles(null); setDialog(null); setNotice(success);
    } catch (e) {
      setDialogError(e.message === 'mismatch' ? 'Máy chủ chưa xác nhận đúng thay đổi. Hãy tải lại trang trước khi thử tiếp.' : errorText(e));
    }
  };
  const toggle = (role, on) => setRoles((prev) => { const base = prev ?? shown.roles; const next = on ? [...new Set([...base, role])] : base.filter((r) => r !== role); return ROLE_ORDER.filter((r) => next.includes(r)); });

  return (
    <>
      <PageHeader title={shown ? shown.fullName || shown.email : 'Người dùng'} description={shown && shown.fullName ? shown.email : undefined}
        breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Người dùng', to: '/admin/users' }, { label: 'Chi tiết' }]} status={shown && <StatusChip domain="account" value={shown.status} />} />
      {notice && <Alert tone="success" className="mb-4">{notice}</Alert>}
      {loading && !shown ? <Skeleton lines={6} /> : error ? <LoadError error={error} onRetry={reload} title="Không tải được người dùng" /> : shown && (
        <div className="grid gap-6 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
          <Card>
            <CardHeader title="Thông tin tài khoản" />
            <KeyValueList columns={2} items={[
              { label: 'Họ và tên', value: shown.fullName },
              { label: 'Email', value: shown.email },
              { label: 'Vai trò', value: <RoleBadges roles={shown.roles} /> },
              { label: 'Xác minh email', value: shown.emailVerified ? <Badge tone="success" icon="check">Đã xác minh</Badge> : <Badge tone="warning" icon="alert">Chưa xác minh</Badge> },
              { label: 'Tham gia', value: formatDateTime(shown.createdAt) },
              { label: 'Mã người dùng', value: <Mono>{shown.id}</Mono> },
            ]} />
            {self && <Alert tone="info" className="mt-4">Đây là tài khoản của bạn: không thể tự khóa hay tự gỡ vai trò Quản trị viên.</Alert>}
          </Card>
          <div className="grid content-start gap-6">
            <Card>
              <CardHeader title="Trạng thái tài khoản" description={shown.status === 'ACTIVE' ? 'Khóa sẽ chặn đăng nhập và thu hồi phiên hiện tại.' : 'Mở khóa cho phép người dùng đăng nhập lại.'} />
              {shown.status === 'ACTIVE'
                ? <Button variant="danger" icon="lock" disabled={self} onClick={() => { setDialogError(''); setDialog('lock'); }}>Khóa tài khoản</Button>
                : <Button variant="secondary" icon="check" onClick={() => { setDialogError(''); setDialog('unlock'); }}>Mở khóa tài khoản</Button>}
            </Card>
            <Card>
              <CardHeader title="Vai trò" description="Có hiệu lực từ lần cấp token kế tiếp của người dùng." />
              <ChoiceGroup legend="Vai trò được cấp">
                {ROLE_ORDER.map((r) => (
                  <Checkbox key={r} label={ROLE[r]} help={r === 'ADMIN' ? 'Toàn quyền quản trị hệ thống' : r === 'ORGANIZER' ? 'Tạo và quản lý sự kiện' : 'Mua vé, xem vé của mình'}
                    checked={draft.includes(r)} disabled={(r === 'ADMIN' && self && shown.roles.includes('ADMIN')) || (r === 'USER' && draft.length === 1 && draft[0] === 'USER')} onChange={(e) => toggle(r, e.target.checked)} />
                ))}
              </ChoiceGroup>
              {draft.length === 0 && <p role="alert" className="mt-2 text-sm font-medium text-danger-800">Cần giữ ít nhất một vai trò.</p>}
              <div className="mt-4 flex flex-wrap gap-2">
                <Button disabled={!changed || draft.length === 0} onClick={() => { setDialogError(''); setDialog('roles'); }}>Lưu vai trò…</Button>
                {changed && <Button variant="ghost" onClick={() => setRoles(null)}>Hoàn tác</Button>}
              </div>
            </Card>
          </div>
        </div>
      )}
      <ConfirmDialog open={dialog === 'lock'} onClose={() => setDialog(null)} title="Khóa tài khoản này?" tone="danger" confirmLabel="Khóa tài khoản" error={dialogError}
        description={shown && `${shown.fullName || shown.email} (${shown.email})`}
        consequences={['Người dùng không thể đăng nhập.', 'Các phiên đăng nhập hiện tại bị thu hồi.', 'Có thể mở khóa lại bất cứ lúc nào.']}
        onConfirm={() => apply(() => usersApi.setStatus(id, 'LOCKED'), 'Đã khóa tài khoản.')} />
      <ConfirmDialog open={dialog === 'unlock'} onClose={() => setDialog(null)} title="Mở khóa tài khoản này?" tone="primary" confirmLabel="Mở khóa" error={dialogError}
        description={shown && `${shown.fullName || shown.email} (${shown.email})`} consequences={['Người dùng có thể đăng nhập lại.']}
        onConfirm={() => apply(() => usersApi.setStatus(id, 'ACTIVE'), 'Đã mở khóa tài khoản.')} />
      <ConfirmDialog open={dialog === 'roles'} onClose={() => setDialog(null)} title="Thay đổi vai trò?" tone={added.includes('ADMIN') || removed.includes('ADMIN') ? 'danger' : 'primary'} confirmLabel="Lưu vai trò" error={dialogError}
        description={shown && `${shown.fullName || shown.email} (${shown.email})`}
        typedConfirm={added.includes('ADMIN') ? 'ADMIN' : undefined}
        consequences={[...added.map((r) => `Cấp vai trò: ${ROLE[r]}${r === 'ADMIN' ? ' (toàn quyền quản trị)' : ''}`), ...removed.map((r) => `Gỡ vai trò: ${ROLE[r]}`), 'Có hiệu lực từ lần cấp token kế tiếp.']}
        onConfirm={() => apply(() => usersApi.setRoles(id, draft), 'Đã cập nhật vai trò.')} />
    </>
  );
}
