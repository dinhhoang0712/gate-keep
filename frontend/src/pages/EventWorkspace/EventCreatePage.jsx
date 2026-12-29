import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/ui';
import EventForm from './EventForm';

export default function EventCreatePage() {
  const navigate = useNavigate();
  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader title="Tạo sự kiện" breadcrumb={[{ label: 'Sự kiện của tôi', to: '/manage' }, { label: 'Tạo sự kiện' }]} description="Sự kiện được lưu ở trạng thái nháp. Bạn thêm loại vé rồi xuất bản khi sẵn sàng." />
      <div className="rounded-xl border border-ink-200 bg-surface p-5 shadow-card sm:p-6">
        <EventForm submitLabel="Tạo sự kiện nháp" onCancel={() => navigate('/manage')} onSaved={(saved) => navigate(`/manage/events/${saved.eventId}/ticket-types`, { state: { created: true } })} />
      </div>
    </div>
  );
}
