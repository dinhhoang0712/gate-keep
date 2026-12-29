import { useState } from 'react';
import { Alert, Button, Input, Select, Textarea } from '../../components/ui';
import { DateTimeField, FileDropzone, fromLocalInputValue, toLocalInputValue } from '../../components/ui/extra';
import { categories } from '../../components/events/eventFields';
import { imageUrl, isValidBannerInput } from '../../utils/eventPresentation';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { api, apiError } from './workspaceApi';
import { buildEventPatch, validateEventForm } from './workspaceUtils';

const toForm = (event) => ({
  name: event?.name || '', category: event?.category || 'OTHER', venue: event?.venue || '', description: event?.description || '',
  startsAt: toLocalInputValue(event?.startsAt), endsAt: toLocalInputValue(event?.endsAt),
  salesStartAt: toLocalInputValue(event?.salesStartAt), salesEndAt: toLocalInputValue(event?.salesEndAt), bannerUrl: event?.bannerUrl || '',
});

/** Create (event = null) or edit an event. onSaved(savedEvent) runs after the server accepted the change. */
export default function EventForm({ event = null, onSaved, onCancel, submitLabel }) {
  const [form, setForm] = useState(() => toForm(event));
  const [file, setFile] = useState(null);
  const [dropzoneKey, setDropzoneKey] = useState(0);
  const [fileError, setFileError] = useState('');
  const [progress, setProgress] = useState(null);
  const [errors, setErrors] = useState({});
  const [serverError, setServerError] = useState('');
  const [busy, setBusy] = useState(false);
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e?.target ? e.target.value : e }));
  const locked = event && ['CANCELLED', 'COMPLETED'].includes(event.status);

  async function submit(ev) {
    ev.preventDefault();
    setServerError('');
    const payload = { ...form, startsAt: fromLocalInputValue(form.startsAt), endsAt: fromLocalInputValue(form.endsAt), salesStartAt: fromLocalInputValue(form.salesStartAt), salesEndAt: fromLocalInputValue(form.salesEndAt) };
    const problems = validateEventForm(payload);
    if (!file && !isValidBannerInput(form.bannerUrl)) problems.bannerUrl = 'Dùng đường dẫn HTTPS hoặc tải ảnh lên.';
    setErrors(problems);
    if (Object.keys(problems).length) return;
    setBusy(true);
    try {
      const bannerUrl = file ? await api.uploadBanner(file, setProgress) : form.bannerUrl.trim();
      const hasSchedule = payload.salesStartAt && payload.salesEndAt;
      let saved;
      if (event) {
        const patch = buildEventPatch(event, { ...payload, bannerUrl });
        saved = Object.keys(patch).length ? await api.updateEvent(event.eventId, patch) : event;
        setForm(toForm(saved || { ...event, ...payload, bannerUrl }));
        setFile(null);
        setFileError('');
        setDropzoneKey((k) => k + 1);
      } else {
        const body = { name: payload.name.trim(), venue: payload.venue.trim() || undefined, description: payload.description.trim() || undefined, startsAt: payload.startsAt, endsAt: payload.endsAt, category: payload.category, status: 'DRAFT' };
        if (bannerUrl) body.bannerUrl = bannerUrl;
        if (hasSchedule) { body.salesStartAt = payload.salesStartAt; body.salesEndAt = payload.salesEndAt; }
        saved = await api.createEvent(body);
      }
      await onSaved(saved);
    } catch (err) { setServerError(err.response ? apiError(err).message : err.message); } finally { setBusy(false); setProgress(null); }
  }

  const existing = (form.bannerUrl || event?.bannerUrl) ? imageUrl(form.bannerUrl || event?.bannerUrl, 'banner', TICKETING_SERVICE_URL) : '';
  return (
    <form onSubmit={submit} noValidate className="space-y-8" aria-describedby={serverError ? 'event-form-error' : undefined}>
      {locked && <Alert tone="warning">Sự kiện này đã {event.status === 'CANCELLED' ? 'bị hủy' : 'kết thúc'} nên không thể chỉnh sửa.</Alert>}
      <fieldset disabled={locked || busy} className="space-y-8">
        <section aria-labelledby="f-basic" className="space-y-4">
          <h2 id="f-basic" className="text-lg font-semibold text-ink-950">Thông tin cơ bản</h2>
          <Input label="Tên sự kiện" required maxLength={160} value={form.name} onChange={set('name')} error={errors.name} />
          <div className="grid gap-4 sm:grid-cols-2">
            <Select label="Danh mục" value={form.category} onChange={set('category')} options={categories.map(([value, label]) => ({ value, label }))} />
            <Input label="Địa điểm" optional maxLength={200} value={form.venue} onChange={set('venue')} />
          </div>
          <Textarea label="Mô tả" optional rows={6} maxLength={4000} value={form.description} onChange={set('description')} help={`${form.description.length}/4000 ký tự`} />
        </section>
        <section aria-labelledby="f-time" className="space-y-4">
          <h2 id="f-time" className="text-lg font-semibold text-ink-950">Thời gian</h2>
          <div className="grid gap-4 sm:grid-cols-2">
            <DateTimeField label="Bắt đầu" required value={form.startsAt} onChange={set('startsAt')} error={errors.startsAt} />
            <DateTimeField label="Kết thúc" required value={form.endsAt} onChange={set('endsAt')} error={errors.endsAt} min={form.startsAt || undefined} />
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <DateTimeField label="Mở bán" optional value={form.salesStartAt} onChange={set('salesStartAt')} showTimezone={false} />
            <DateTimeField label="Đóng bán" optional value={form.salesEndAt} onChange={set('salesEndAt')} error={errors.salesEndAt} showTimezone={false} />
          </div>
          <p className="text-sm text-ink-600">Để trống cả hai ô mở/đóng bán để bán từ khi xuất bản đến khi sự kiện kết thúc.</p>
        </section>
        <section aria-labelledby="f-banner" className="space-y-4">
          <h2 id="f-banner" className="text-lg font-semibold text-ink-950">Ảnh bìa</h2>
          <FileDropzone key={dropzoneKey} label="Ảnh bìa sự kiện" previewUrl={existing || undefined} onChange={(f) => { setFile(f); setFileError(''); }} onReject={setFileError} error={fileError} />
          {progress !== null && <p role="status" className="text-sm text-ink-700">Đang tải ảnh lên… {progress}%</p>}
          {!file && <Input label="Hoặc dùng liên kết ảnh HTTPS" optional value={form.bannerUrl.startsWith('/api/') ? '' : form.bannerUrl} onChange={set('bannerUrl')} error={errors.bannerUrl} placeholder="https://" help="Ảnh đã tải lên được lưu trong hệ thống; chỉ nhập liên kết nếu muốn thay bằng ảnh ngoài." />}
        </section>
      </fieldset>
      {serverError && <Alert tone="danger" className="" ><span id="event-form-error">{serverError}</span></Alert>}
      <div className="flex flex-wrap gap-3">
        <Button type="submit" loading={busy} loadingLabel="Đang lưu…" disabled={locked}>{submitLabel || (event ? 'Lưu thay đổi' : 'Tạo sự kiện')}</Button>
        {onCancel && <Button variant="secondary" onClick={onCancel} disabled={busy}>Hủy</Button>}
      </div>
    </form>
  );
}
