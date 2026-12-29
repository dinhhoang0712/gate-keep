import { Alert, Card, CardHeader } from '../../components/ui';
import EventForm from './EventForm';
import { useEventWorkspace } from './workspaceContext';
import { useState } from 'react';

export default function SettingsTab() {
  const { event, reload } = useEventWorkspace();
  const [saved, setSaved] = useState(false);
  return (
    <div className="max-w-3xl space-y-4">
      {saved && <Alert tone="success">Đã lưu thông tin sự kiện.</Alert>}
      <Card>
        <CardHeader title="Cài đặt sự kiện" description="Chỉ các trường bạn thay đổi mới được gửi lên máy chủ." />
        <EventForm key={event.eventId} event={event} onSaved={async () => { setSaved(true); reload(); }} />
      </Card>
    </div>
  );
}
