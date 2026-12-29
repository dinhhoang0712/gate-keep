import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import Header from '../../components/layout/Header';
import Footer from '../../components/layout/Footer';
import { OUTCOME_LABELS, admissionHistoryService, historyError } from '../../services/admissionHistoryService';

const empty = { outcome: '', deviceId: '', from: '', to: '' };

/** Manager view of admission attempts for one event: paginated, filterable, no QR payload and no holder PII. */
export default function AdmissionHistory() {
  const { eventId } = useParams();
  const [filters, setFilters] = useState(empty), [page, setPage] = useState(0), [size] = useState(20);
  const [data, setData] = useState(null), [error, setError] = useState(''), [loading, setLoading] = useState(true), [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    admissionHistoryService.list(eventId, { ...filters, page, size }, controller.signal)
      .then((body) => { if (!controller.signal.aborted) { setData(body); setError(''); } })
      .catch((failure) => { if (!controller.signal.aborted) setError(historyError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [eventId, filters, page, size, revision]);
  const change = (key, value) => { setLoading(true); setFilters((old) => ({ ...old, [key]: value })); setPage(0); };
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  return <><Header /><main className="ci-container" style={{ padding: '1.5rem' }}>
    <nav aria-label="Đường dẫn"><Link to={`/manage/events/${encodeURIComponent(eventId)}`}>← Quay lại sự kiện</Link></nav>
    <h1>Lịch sử soát vé</h1>
    <p>Các lượt thiết bị gửi lên máy chủ. Lượt gửi lại cùng một yêu cầu không được tính thêm. Không hiển thị nội dung QR hay thông tin người giữ vé.</p>
    <div role="group" aria-label="Bộ lọc" style={{ display: 'flex', gap: '.75rem', flexWrap: 'wrap', margin: '1rem 0' }}>
      <select aria-label="Kết quả" value={filters.outcome} onChange={(e) => change('outcome', e.target.value)}><option value="">Tất cả kết quả</option>{Object.entries(OUTCOME_LABELS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>
      <input aria-label="Mã thiết bị" placeholder="Mã thiết bị (UUID)" value={filters.deviceId} pattern="[0-9a-fA-F-]{36}" onChange={(e) => { const v = e.target.value.trim(); if (!v || /^[0-9a-fA-F-]{36}$/.test(v)) change('deviceId', v); else setFilters((old) => ({ ...old, deviceId: v })); }} />
      <label>Từ <input type="datetime-local" value={filters.from} onChange={(e) => change('from', e.target.value)} /></label>
      <label>Đến <input type="datetime-local" value={filters.to} onChange={(e) => change('to', e.target.value)} /></label>
      <button onClick={() => { setLoading(true); setFilters(empty); setPage(0); }}>Xóa bộ lọc</button>
    </div>
    {error ? <p role="alert">{error} <button onClick={() => { setLoading(true); setRevision((n) => n + 1); }}>Thử lại</button></p>
      : loading && !data ? <p role="status">Đang tải…</p>
        : !data?.items?.length ? <p role="status">Chưa có lượt soát vé nào phù hợp.</p>
          : <table data-testid="admission-table"><thead><tr><th>Thời gian</th><th>Kết quả</th><th>Thiết bị</th><th>Vé</th><th>Lượt vào</th></tr></thead>
            <tbody>{data.items.map((row) => <tr key={row.id}><td>{new Date(row.serverReceivedAt).toLocaleString('vi-VN')}</td><td>{OUTCOME_LABELS[row.outcome] || row.outcome}</td><td>{row.deviceLabel || '—'}</td><td>{row.ticketId ? `…${String(row.ticketId).slice(-8)}` : '—'}</td><td>{row.entryNo ?? '—'}</td></tr>)}</tbody></table>}
    {data && <footer style={{ marginTop: '1rem' }}>Tổng {data.total} lượt · Trang {page + 1}/{pages}{' '}
      <button disabled={page === 0 || loading} onClick={() => { setLoading(true); setPage(page - 1); }}>‹ Trước</button>{' '}
      <button disabled={page + 1 >= pages || loading} onClick={() => { setLoading(true); setPage(page + 1); }}>Sau ›</button></footer>}
  </main><Footer /></>;
}
