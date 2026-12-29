import { Link } from 'react-router-dom';
import { Alert, Badge, EmptyState, PageHeader, Pagination, Select, StatusChip, Table } from '../../components/ui';
import { FilterBar } from '../../components/ui/extra';
import { formatDate } from '../../components/ui/format';
import { userFilterHonored, usersApi } from './api';
import { ROLE } from './labels';
import { ListSkeleton, LoadError } from './common';
import { useRemote, useUrlFilters } from './hooks';

const SIZE = 10;
export const RoleBadges = ({ roles = [] }) => (
  <span className="flex flex-wrap gap-1">{roles.map((r) => <Badge key={r} tone={r === 'ADMIN' ? 'danger' : r === 'ORGANIZER' ? 'brand' : 'neutral'} icon={r === 'ADMIN' ? 'shield' : r === 'ORGANIZER' ? 'calendar' : 'user'}>{ROLE[r] || r}</Badge>)}</span>
);

export default function AdminUsers() {
  const { values, page, set, reset, active } = useUrlFilters({ q: '', role: '', status: '', sort: '' });
  const { data, loading, error, reload } = useRemote((signal) => usersApi.list({ q: values.q.trim(), role: values.role, status: values.status, sort: values.sort, page: page - 1, size: SIZE }, signal), [values.q, values.role, values.status, values.sort, page]);
  const columns = [
    { key: 'user', header: 'Người dùng', primary: true, render: (u) => <Link className="font-semibold text-brand-700 underline-offset-2 hover:underline" to={`/admin/users/${u.id}`}>{u.fullName || 'Chưa cập nhật tên'}<span className="block text-sm font-normal text-ink-600 break-all">{u.email}</span></Link> },
    { key: 'roles', header: 'Vai trò', render: (u) => <RoleBadges roles={u.roles} /> },
    { key: 'status', header: 'Tài khoản', render: (u) => <StatusChip domain="account" value={u.status} /> },
    { key: 'verified', header: 'Email', render: (u) => (u.emailVerified ? <Badge tone="success" icon="check">Đã xác minh</Badge> : <Badge tone="warning" icon="alert">Chưa xác minh</Badge>) },
    { key: 'createdAt', header: 'Tham gia', render: (u) => formatDate(u.createdAt) || '–' },
  ];
  const rows = data?.content || [];
  const filters = { q: values.q.trim(), role: values.role, status: values.status };
  const honored = userFilterHonored(rows, filters);
  // Older identity-service builds ignore q/role/status: fall back to filtering the loaded page and say so (never pass it off as a server result).
  const items = honored ? rows : rows.filter((u) => userFilterHonored([u], filters));
  const total = honored ? data?.totalElements ?? 0 : items.length;
  return (
    <>
      <PageHeader title="Người dùng" description="Tìm, khóa/mở khóa tài khoản và cấp vai trò. Mọi thay đổi đều cần xác nhận." breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Người dùng' }]} />
      <div className="grid gap-4">
        <FilterBar search={values.q} onSearch={(q) => set({ q })} placeholder="Tìm theo tên hoặc email" searchLabel="Tìm người dùng" onReset={active ? reset : undefined}
          summary={loading ? 'Đang tải…' : `${total} người dùng${active ? ' phù hợp bộ lọc' : ''}`}>
          <Select label="Vai trò" wrapperClassName="min-w-36 flex-1" value={values.role} onChange={(e) => set({ role: e.target.value })} placeholder="Mọi vai trò" options={Object.entries(ROLE).map(([value, l]) => ({ value, label: l }))} aria-label="Lọc theo vai trò" />
          <Select label="Sắp xếp" wrapperClassName="min-w-36 flex-1" value={values.sort} onChange={(e) => set({ sort: e.target.value })} placeholder="Mới tham gia trước" options={[{ value: 'oldest', label: 'Cũ nhất trước' }, { value: 'email', label: 'Email A–Z' }]} />
          <Select label="Trạng thái" wrapperClassName="min-w-36 flex-1" value={values.status} onChange={(e) => set({ status: e.target.value })} placeholder="Mọi trạng thái" options={[{ value: 'ACTIVE', label: 'Hoạt động' }, { value: 'LOCKED', label: 'Đã khóa' }]} aria-label="Lọc theo trạng thái" />
        </FilterBar>
        {!honored && <Alert tone="warning" title="Máy chủ chưa hỗ trợ lọc">Bản identity-service hiện tại bỏ qua bộ lọc nên chỉ lọc được trong trang đang xem ({rows.length} người). Số lượng bên dưới chỉ tính trong trang này.</Alert>}
        {loading && !data ? <ListSkeleton /> : error ? <LoadError error={error} onRetry={reload} /> : (
          <>
            <Table caption="Danh sách người dùng" columns={columns} rows={items} getRowKey={(u) => u.id} busy={loading}
              empty={<EmptyState icon="users" title={active ? 'Không có người dùng phù hợp' : 'Chưa có người dùng'} description={active ? 'Thử đổi từ khóa hoặc bỏ bớt bộ lọc.' : undefined} action={active ? <button type="button" onClick={reset} className="font-semibold text-brand-700 underline">Xóa bộ lọc</button> : undefined} />} />
            {honored && total > SIZE && <Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => set({ page: p })} />}
          </>
        )}
      </div>
    </>
  );
}
