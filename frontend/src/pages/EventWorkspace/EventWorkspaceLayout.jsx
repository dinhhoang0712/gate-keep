import { useMemo, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate, useParams } from 'react-router-dom';
import { Alert, Badge, Button, ErrorState, Icon, Modal, Select, Skeleton, Textarea } from '../../components/ui';
import { formatDateRange } from '../../components/ui/format';
import EventImage from '../../components/events/EventImage';
import { EventWorkspaceContext } from './workspaceContext';
import { api, apiError } from './workspaceApi';
import { capabilities, eventStatus } from './workspaceUtils';
import { WORKSPACE_TABS } from './workspaceTabs';
import { useAsync } from './useAsync';

// Hook for tabs: `import { useEventWorkspace } from '../EventWorkspace/workspaceContext'` (see contract in that file).


// Tabs are separate routes, so the layout remounts on every tab switch; this tiny cache lets the header paint instantly
// while the fresh copy loads (stale-while-revalidate). Cleared per event on reload.
const cache = new Map();

function PublishDialog({ open, event, onClose, onDone }) {
  const [busy, setBusy] = useState(false); const [error, setError] = useState('');
  const run = async () => {
    setBusy(true); setError('');
    try { await api.updateEvent(event.eventId, { status: 'PUBLISHED' }); await onDone('Đã xuất bản sự kiện. Khách có thể xem và mua vé.'); } catch (e) { setError(apiError(e).message); } finally { setBusy(false); }
  };
  return <Modal open={open} onClose={onClose} title="Xuất bản sự kiện?" description="Sự kiện sẽ hiển thị công khai và khách có thể đặt vé trong khung giờ mở bán."
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Để sau</Button><Button onClick={run} loading={busy} loadingLabel="Đang xuất bản…">Xuất bản</Button></>}>
    <p className="text-sm text-ink-700">Hãy chắc chắn bạn đã tạo ít nhất một loại vé trước khi xuất bản.</p>
    {error && <Alert tone="danger" className="mt-3">{error}</Alert>}
  </Modal>;
}

function CancelDialog({ open, event, onClose, onDone }) {
  const [reason, setReason] = useState(''); const [typed, setTyped] = useState(''); const [busy, setBusy] = useState(false); const [error, setError] = useState('');
  const ok = reason.trim().length >= 3 && typed.trim() === event.name.trim();
  const run = async () => {
    setBusy(true); setError('');
    try { await api.updateEvent(event.eventId, { status: 'CANCELLED', cancelReason: reason.trim() }); await onDone('Đã hủy sự kiện.'); } catch (e) { setError(apiError(e).message); } finally { setBusy(false); }
  };
  return <Modal open={open} onClose={busy ? undefined : onClose} title="Hủy sự kiện?" description="Không thể hoàn tác: sự kiện đã hủy không thể xuất bản lại."
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Giữ sự kiện</Button><Button variant="danger" onClick={run} loading={busy} loadingLabel="Đang hủy…" disabled={!ok}>Hủy sự kiện</Button></>}>
    <ul className="mb-4 list-disc space-y-1 pl-5 text-sm text-ink-700"><li>Ngừng bán vé và hiển thị trạng thái "Đã hủy" cho khách.</li><li>Lý do được lưu lại và gửi kèm thông báo cho người đã mua vé.</li></ul>
    <Textarea label="Lý do hủy" required rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} help="Ít nhất 3 ký tự." />
    <div className="mt-3"><label className="mb-1 block text-sm font-semibold text-ink-800" htmlFor="cancel-typed">Gõ đúng tên sự kiện để xác nhận: <span className="font-bold">{event.name}</span></label>
      <input id="cancel-typed" className="min-h-11 w-full rounded-md border-[1.5px] border-ink-300 bg-surface px-3.5 text-base" value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" /></div>
    {error && <Alert tone="danger" className="mt-3">{error}</Alert>}
  </Modal>;
}

export default function EventWorkspaceLayout({ eventId: eventIdProp, children }) {
  const params = useParams();
  const eventId = eventIdProp || params.eventId;
  const navigate = useNavigate();
  const location = useLocation();
  const [dialog, setDialog] = useState(null);
  const [notice, setNotice] = useState('');
  const res = useAsync(async (signal) => {
    // GET /api/event/{id} is public; the protected report is the management-access proof (403/404 -> permission-denied state).
    const [event, report] = await Promise.all([api.detail(eventId, signal), api.report(eventId, signal)]);
    cache.set(eventId, { event, report });
    return { event, report };
  }, [eventId]);
  const denied = res.error && (res.error.status === 403 || res.error.status === 404);
  if (denied) cache.delete(eventId);
  const fresh = res.data?.event?.eventId === eventId ? res.data : null;
  const snapshot = denied ? null : fresh ?? cache.get(eventId) ?? null;
  const state = { event: snapshot?.event ?? null, report: snapshot?.report ?? null, loading: res.loading && !snapshot, error: res.error };
  const reload = res.reload;
  const can = useMemo(() => capabilities(state.event), [state.event]);
  const value = { ...state, reload, can };

  const done = async (message) => { setDialog(null); setNotice(message); reload(); };
  const { event, error, loading } = state;
  const base = `/manage/events/${encodeURIComponent(eventId)}`;
  const current = WORKSPACE_TABS.flatMap((g) => g.items).find((t) => location.pathname.startsWith(`${base}/${t.path}`))?.path || 'overview';

  return (
    <EventWorkspaceContext.Provider value={value}>
      <div className="mx-auto w-full max-w-7xl">
        <nav aria-label="Đường dẫn" className="mb-3 text-sm text-ink-500"><Link to="/manage" className="font-medium text-ink-600 underline-offset-2 hover:text-brand-800 hover:underline">Sự kiện của tôi</Link> <Icon name="chevronRight" size={14} className="inline text-ink-400" /> <span className="font-semibold text-ink-800">{event?.name || 'Chi tiết sự kiện'}</span></nav>

        {loading && !event && <div aria-busy="true"><Skeleton className="h-28 w-full" label="Đang tải sự kiện" /><Skeleton className="mt-4 h-12 w-full" /></div>}
        {denied && <ErrorState title={error.status === 403 ? 'Bạn không có quyền quản lý sự kiện này' : 'Không tìm thấy sự kiện'} description={error.message} onRetry={reload} />}
        {error && !denied && <ErrorState title="Không tải được sự kiện" description={error.message} onRetry={reload} />}

        {event && !denied && <>
          <header className="mb-4 grid grid-cols-[4.5rem_1fr] gap-x-3 gap-y-3 rounded-xl border border-ink-200 bg-surface p-3 shadow-card sm:grid-cols-[11rem_1fr_auto] sm:items-center sm:gap-x-4 sm:p-4">
            <EventImage bannerUrl={event.bannerUrl} alt={`Ảnh bìa ${event.name}`} variant="thumbnail" className="aspect-video w-full rounded-lg object-cover" />
            <div className="min-w-0 flex-1">
              <div className="mb-1"><Badge tone={eventStatus(event.status).tone} icon={eventStatus(event.status).icon}>{eventStatus(event.status).label}</Badge></div>
              <h1 className="break-words text-xl font-semibold text-ink-950 sm:text-2xl">{event.name}</h1>
              <p className="mt-1 flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-ink-600"><span className="inline-flex items-center gap-1"><Icon name="calendar" size={16} />{formatDateRange(event.startsAt, event.endsAt)}</span>{event.venue && <span className="inline-flex items-center gap-1"><Icon name="home" size={16} />{event.venue}</span>}</p>
            </div>
            <div className="col-span-2 flex flex-wrap gap-2 sm:col-span-1 sm:flex-col sm:items-stretch">
              {can.publish && <Button onClick={() => setDialog('publish')} icon="check">Xuất bản</Button>}
              {event.status === 'PUBLISHED' && <Link to={`/events/${encodeURIComponent(event.eventId)}`} className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border-[1.5px] border-ink-300 px-4 text-sm font-semibold text-ink-800 hover:bg-ink-100">Xem trang công khai <Icon name="arrowRight" size={16} /></Link>}
              {can.cancel && <Button variant="secondary" onClick={() => setDialog('cancel')}>Hủy sự kiện</Button>}
            </div>
          </header>
          {event.status === 'CANCELLED' && <Alert tone="danger" title="Sự kiện đã bị hủy" className="mb-4">Không thể bán hoặc chỉnh sửa. Dữ liệu vé và báo cáo vẫn xem được.</Alert>}
          {notice && <Alert tone="success" className="mb-4" action={<Button size="sm" variant="ghost" onClick={() => setNotice('')}>Đóng</Button>}>{notice}</Alert>}

          <nav aria-label="Các mục của sự kiện" className="mb-6">
            <div className="md:hidden"><Select label="Mục đang xem" value={current} onChange={(e) => navigate(`${base}/${e.target.value}`)}>
              {WORKSPACE_TABS.map((g) => <optgroup key={g.group} label={g.group}>{g.items.map((t) => <option key={t.path} value={t.path}>{t.label}</option>)}</optgroup>)}
            </Select></div>
            <div className="hidden flex-wrap gap-x-6 gap-y-2 border-b border-ink-200 md:flex">
              {WORKSPACE_TABS.map((g) => <div key={g.group} role="group" aria-label={g.group}>
                <p className="mb-0.5 text-xs font-semibold uppercase tracking-wide text-ink-500">{g.group}</p>
                <ul className="flex gap-1">{g.items.map((t) => <li key={t.path}><NavLink to={`${base}/${t.path}`}
                  className={({ isActive }) => `-mb-px inline-flex min-h-11 items-center border-b-[3px] px-3 text-sm font-semibold transition-colors ${isActive ? 'border-brand-600 text-brand-800' : 'border-transparent text-ink-600 hover:text-ink-950'}`}>{t.label}</NavLink></li>)}</ul>
              </div>)}
            </div>
          </nav>

          <section aria-label="Nội dung mục đang chọn">{children ?? <Outlet />}</section>
          <PublishDialog open={dialog === 'publish'} event={event} onClose={() => setDialog(null)} onDone={done} />
          {dialog === 'cancel' && <CancelDialog open event={event} onClose={() => setDialog(null)} onDone={done} />}
        </>}
      </div>
    </EventWorkspaceContext.Provider>
  );
}

/** Test/dev helper for orgB: render tabs against a fake workspace without the network. */
export function EventWorkspaceTestProvider({ value, children }) {
  return <EventWorkspaceContext.Provider value={value}>{children}</EventWorkspaceContext.Provider>;
}
