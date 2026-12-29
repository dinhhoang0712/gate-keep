import AdminLayout from '../../components/layout/AdminLayout';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { adminPaymentService, paymentError } from '../../services/adminPaymentService';
import { Dialog, Icon } from '../EventManagementPage/managementUi';
import { canRefund, caseStateLabels, caseTypeLabels, createPreviewService, dateTime, dispositionLabels, environmentLabels, isUuid, money, previewPayment, providerLabels, reasonProblem, REASON_MAX, reconciliationLabels, refundStateLabels, statusLabels } from './paymentUtils';
import '../EventManagementPage/event-management.css';
import '../AdminUsersPage/admin-users.css';
import '../AdminDevicesPage/admin-devices.css';
import './admin-payments.css';

function CopyId({ label, value }) {
  const [message, setMessage] = useState('');
  async function copy() {
    try { await navigator.clipboard.writeText(value); setMessage(`Đã sao chép ${label.toLowerCase()}.`); }
    catch { setMessage('Không thể sao chép tự động. Bạn có thể chọn và sao chép mã.'); }
  }
  return <div className="ap-id"><span>{label}</span><div><strong>{value}</strong><button type="button" aria-label={`Sao chép ${label.toLowerCase()}`} onClick={copy}>⧉</button></div>{message && <small role="status">{message}</small>}</div>;
}

function RefundDialog({ payment, api, close, complete, uncertain }) {
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [reason, setReason] = useState(''), [touched, setTouched] = useState(false);
  const lock = useRef(false);
  const problem = reasonProblem(reason);
  async function submit(event) {
    event.preventDefault();
    setTouched(true);
    if (lock.current || !canRefund(payment) || problem) return;
    lock.current = true; setBusy(true); setError('');
    try {
      const result = await api.refund(payment.paymentRequestId, reason.trim());
      const inFlight = ['CLAIMED', 'SUBMITTING', 'UNCONFIRMED'].includes(result?.refundState);
      if (!result || result.paymentRequestId !== payment.paymentRequestId || result.reservationId !== payment.reservationId || (result.status !== 'REFUNDED' && !inFlight) || result.amountCents !== payment.amountCents || result.provider !== payment.provider) {
        throw new Error('unconfirmed');
      }
      complete(result);
    } catch (failure) {
      setError(paymentError(failure));
      uncertain();
    } finally { setBusy(false); }
  }
  return <Dialog title="Xác nhận hoàn tiền" close={close} busy={busy}>
    <form className="ap-refund-form" onSubmit={submit} aria-busy={busy}>
      <p className="ap-warning">Bạn có chắc chắn muốn hoàn tiền cho giao dịch này? Hành động này không thể hoàn tác.</p>
      <dl className="ap-refund-summary"><dt>Mã thanh toán</dt><dd>{payment.paymentRequestId}</dd><dt>Mã đặt chỗ</dt><dd>{payment.reservationId}</dd><dt>Cổng thanh toán</dt><dd>{providerLabels[payment.provider]}</dd><dt>Số tiền hoàn toàn bộ</dt><dd className="ap-amount">{money(payment.amountCents)}</dd></dl>
      <p className="ad-muted">Hoàn toàn bộ qua VNPay. Trạng thái các vé liên quan sẽ được cập nhật sau khi xử lý hoàn tiền.</p>
      <label htmlFor="ap-refund-reason">Lý do hoàn tiền (bắt buộc)</label>
      <textarea id="ap-refund-reason" value={reason} maxLength={REASON_MAX + 50} rows={3} disabled={busy} aria-required="true" aria-invalid={touched && !!problem} aria-describedby="ap-refund-reason-help" onChange={(e) => { setReason(e.target.value); setError(''); }} onBlur={() => setTouched(true)} />
      <small id="ap-refund-reason-help" className={touched && problem ? 'au-message error' : 'ad-muted'}>{touched && problem ? problem : `${reason.trim().length}/${REASON_MAX} ký tự. Lý do được lưu để kiểm toán.`}</small>
      {error && <p role="alert" className="au-message error">{error}</p>}
      <div className="em-form-actions"><button type="button" disabled={busy} onClick={close}>{error ? 'Đóng và tra cứu lại' : 'Hủy'}</button><button type="submit" className="danger" disabled={busy || !!error}>{busy ? 'Đang hoàn tiền…' : 'Xác nhận hoàn tiền'}</button></div>
    </form>
  </Dialog>;
}

function UnresolvedVnpayNotice({ api }) {
  const [count, setCount] = useState(0);
  useEffect(() => {
    if (!api.list) return undefined;
    const c = new AbortController();
    api.list({ status: 'PENDING', provider: 'VNPAY', refundState: '', reconciliationState: '', page: 0, size: 1 }, c.signal)
      .then((r) => setCount(Number.isSafeInteger(r?.total) ? r.total : 0)).catch(() => {});
    return () => c.abort();
  }, [api]);
  if (!count) return null;
  return <section role="status" className="ap-panel" data-testid="unresolved-vnpay-notice"><h2>Giao dịch VNPay lịch sử chưa có kết quả cuối cùng ({count})</h2>
    <p className="ap-warning">Cổng VNPay hiện không nhận giao dịch mới và có thể không đối soát tự động. Các giao dịch này giữ nguyên trạng thái, chưa được coi là thất bại, và vé liên quan vẫn được giữ. Không tạo giao dịch khác để thay thế; hãy tra cứu theo mã đặt chỗ và chờ xác nhận từ VNPay hoặc quyết định của Technical Lead.</p></section>;
}

function PaymentList({ api, onOpen }) {
  const [filters, setFilters] = useState({ status: '', provider: '', refundState: '', reconciliationState: '' });
  const [page, setPage] = useState(0), [data, setData] = useState(null), [error, setError] = useState('');
  useEffect(() => {
    if (!api.list) return undefined;
    const c = new AbortController();
    api.list({ ...filters, page, size: 10 }, c.signal).then((r) => { setData(Array.isArray(r?.items) ? r : { items: [], page: 0, size: 10, total: 0 }); setError(''); }).catch((e) => { if (!c.signal.aborted) setError(paymentError(e)); });
    return () => c.abort();
  }, [api, filters, page]);
  if (!api.list) return null;
  const set = (key) => (e) => { setPage(0); setFilters((f) => ({ ...f, [key]: e.target.value })); };
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  return <section className="ap-panel" aria-labelledby="ap-list-title"><h2 id="ap-list-title"><Icon name="money" />Danh sách giao dịch</h2>
    <div className="ap-search-row">
      <label>Trạng thái<select value={filters.status} onChange={set('status')}><option value="">Tất cả</option>{Object.entries(statusLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
      <label>Cổng<select value={filters.provider} onChange={set('provider')}><option value="">Tất cả</option>{Object.entries(providerLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
      <label>Hoàn tiền<select value={filters.refundState} onChange={set('refundState')}><option value="">Tất cả</option>{Object.entries(refundStateLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
      <label>Đối soát<select value={filters.reconciliationState} onChange={set('reconciliationState')}><option value="">Tất cả</option>{Object.entries(reconciliationLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
    </div>
    {error && <p role="alert" className="au-message error">{error}</p>}
    {data && !data.items.length && <p className="ad-muted">Không có giao dịch phù hợp bộ lọc.</p>}
    {data?.items.length > 0 && <table className="ap-table"><caption className="ap-sr-only">Danh sách giao dịch</caption><thead><tr><th scope="col">Mã thanh toán</th><th scope="col">Số tiền</th><th scope="col">Trạng thái</th><th scope="col">Môi trường</th><th scope="col">Hoàn tiền</th><th scope="col" /></tr></thead>
      <tbody>{data.items.map((p) => <tr key={p.paymentRequestId}><td>{p.paymentRequestId}</td><td>{money(p.amountCents)}</td><td>{statusLabels[p.status] || p.status}</td><td>{environmentLabels[p.providerEnvironment] || p.providerEnvironment}</td><td>{refundStateLabels[p.refundState] || p.refundState}</td><td><button type="button" onClick={() => onOpen(p.paymentRequestId)}>Chọn</button></td></tr>)}</tbody></table>}
    {data && <div className="em-form-actions"><button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</button><span>Trang {page + 1}/{pages}</span><button type="button" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Sau</button></div>}
  </section>;
}

const DISPOSITION_ACTIONS = ['RECORD_ACTION', 'RECHECK_PROVIDER', 'NON_FINANCIAL_CLOSE', 'EXTERNAL_REFUND_RECORDED'];

function CaseQueue({ api }) {
  const [filters, setFilters] = useState({ state: '', overdue: false });
  const [data, setData] = useState(null), [error, setError] = useState(''), [selected, setSelected] = useState(null), [tick, setTick] = useState(0);
  useEffect(() => {
    if (!api.cases) return undefined;
    const c = new AbortController();
    api.cases({ ...filters, size: 20 }, c.signal).then((r) => { setData(Array.isArray(r?.items) ? r : { items: [], page: 0, size: 10, total: 0 }); setError(''); }).catch((e) => { if (!c.signal.aborted) setError(paymentError(e)); });
    return () => c.abort();
  }, [api, filters, tick]);
  if (!api.cases) return null;
  return <section className="ap-panel" aria-labelledby="ap-cases-title"><h2 id="ap-cases-title"><Icon name="coupon" />Hàng đợi xử lý tài chính</h2>
    <div className="ap-search-row"><label>Trạng thái<select value={filters.state} onChange={(e) => setFilters((f) => ({ ...f, state: e.target.value }))}><option value="">Tất cả</option>{Object.entries(caseStateLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
      <label><input type="checkbox" checked={filters.overdue} onChange={(e) => setFilters((f) => ({ ...f, overdue: e.target.checked }))} />Chỉ hiện case quá hạn</label></div>
    {error && <p role="alert" className="au-message error">{error}</p>}
    {data && !data.items.length && <p className="ad-muted">Không có case tài chính nào.</p>}
    {data?.items.length > 0 && <ul className="ap-cases">{data.items.map((c) => <li key={c.caseId}><button type="button" onClick={() => setSelected(c.caseId)}>{caseTypeLabels[c.caseType] || c.caseType} · {caseStateLabels[c.state] || c.state}{c.overdue ? ' · QUÁ HẠN' : ''}</button><small> Mở lúc {dateTime(c.openedAt)}</small></li>)}</ul>}
    {selected && <CaseDetailPanel key={selected} api={api} caseId={selected} changed={() => setTick((t) => t + 1)} close={() => setSelected(null)} />}
  </section>;
}

function CaseDetailPanel({ api, caseId, changed, close }) {
  const [detail, setDetail] = useState(null), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const [action, setAction] = useState('RECORD_ACTION'), [reason, setReason] = useState(''), [evType, setEvType] = useState(''), [evRef, setEvRef] = useState('');
  const [version, setVersion] = useState(0);
  useEffect(() => {
    const c = new AbortController();
    api.caseDetail(caseId, c.signal).then((d) => { setDetail(d); setError(''); }).catch((e) => { if (!c.signal.aborted) setError(paymentError(e)); });
    return () => c.abort();
  }, [api, caseId, version]);
  const problem = reasonProblem(reason);
  async function run(fn) {
    if (busy) return;
    setBusy(true); setError('');
    try { await fn(); setReason(''); setVersion((v) => v + 1); changed(); } catch (e) { setError(paymentError(e)); } finally { setBusy(false); }
  }
  const fc = detail?.financialCase;
  return <div className="ap-case-detail" role="region" aria-label="Chi tiết case tài chính">
    <button type="button" onClick={close}>Đóng</button>
    {error && <p role="alert" className="au-message error">{error}</p>}
    {fc && <><h3>{caseTypeLabels[fc.caseType] || fc.caseType}</h3>
      <dl className="ap-data"><dt>Trạng thái</dt><dd>{caseStateLabels[fc.state] || fc.state}</dd><dt>Mức độ</dt><dd>{fc.severity}</dd><dt>Môi trường</dt><dd>{environmentLabels[fc.providerEnvironment] || fc.providerEnvironment}</dd><dt>Hạn tiếp nhận</dt><dd>{dateTime(fc.ackDueAt)}</dd><dt>Hạn xử lý</dt><dd>{dateTime(fc.actionDueAt)}</dd><dt>Tóm tắt</dt><dd>{fc.summary}</dd></dl>
      {fc.overdue && <p role="alert" className="au-message error">Case đã quá hạn xử lý.</p>}
      <h4>Lịch sử xử lý (chỉ ghi thêm, không sửa)</h4>
      {!detail.dispositions.length ? <p className="ad-muted">Chưa có hành động nào.</p> : <ol>{detail.dispositions.map((d) => <li key={d.dispositionId}>{dateTime(d.occurredAt)} · {dispositionLabels[d.action] || d.action} · {d.actor}{d.reason ? ` — ${d.reason}` : ''}</li>)}</ol>}
      {fc.state !== 'CLOSED' && <form onSubmit={(e) => e.preventDefault()}>
        {fc.state === 'OPEN' && <button type="button" disabled={busy} onClick={() => run(() => api.acknowledge(caseId))}>Tiếp nhận case</button>}
        <label htmlFor="ap-case-action">Hành động</label>
        <select id="ap-case-action" value={action} onChange={(e) => setAction(e.target.value)}>{DISPOSITION_ACTIONS.map((a) => <option key={a} value={a}>{dispositionLabels[a]}</option>)}</select>
        <label htmlFor="ap-case-reason">Lý do (bắt buộc)</label>
        <textarea id="ap-case-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} aria-invalid={!!reason && !!problem} />
        {action === 'EXTERNAL_REFUND_RECORDED' && <><label htmlFor="ap-case-evt">Loại bằng chứng</label><input id="ap-case-evt" value={evType} onChange={(e) => setEvType(e.target.value)} /><label htmlFor="ap-case-evr">Mã tham chiếu bằng chứng</label><input id="ap-case-evr" value={evRef} onChange={(e) => setEvRef(e.target.value)} /></>}
        <button type="button" disabled={busy || !!problem} onClick={() => run(() => api.disposition(caseId, { action, reason: reason.trim(), evidenceType: evType || undefined, evidenceReference: evRef || undefined }))}>Ghi nhận</button>
      </form>}</>}
  </div>;
}

function Workspace({ preview }) {
  const [searchParams] = useSearchParams();
  const reservationId = searchParams.get('reservationId');
  const api = useMemo(() => preview ? createPreviewService() : adminPaymentService, [preview]);
  const [query, setQuery] = useState(preview ? previewPayment.reservationId : isUuid(reservationId || '') ? reservationId : '');
  const [lookupType, setLookupType] = useState('reservation');
  const [payment, setPayment] = useState(null), [loading, setLoading] = useState(false), [error, setError] = useState('');
  const [notice, setNotice] = useState(''), [modal, setModal] = useState(null), [needsLookup, setNeedsLookup] = useState(false);
  const controller = useRef(null), lookupLock = useRef(false);
  useEffect(() => () => controller.current?.abort(), []);
  async function lookup(event) {
    event.preventDefault();
    if (lookupLock.current) return;
    const id = query.trim();
    setPayment(null); setNotice(''); setError(''); setModal(null);
    if (!isUuid(id)) { setError('Vui lòng nhập mã đặt chỗ đúng định dạng UUID (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx).'); return; }
    lookupLock.current = true; setLoading(true);
    controller.current = new AbortController();
    const signal = controller.current.signal;
    try {
      const result = await api.lookup(id, signal, lookupType);
      if (!result || !isUuid(result.paymentRequestId || '') || !isUuid(result.reservationId || '') || !Number.isSafeInteger(result.amountCents) || result.amountCents < 0 || typeof result.status !== 'string' || (lookupType === 'payment' ? result.paymentRequestId : result.reservationId)?.toLowerCase() !== id.toLowerCase()) throw new Error('Phản hồi tra cứu không khớp mã giao dịch.');
      if (!signal.aborted) { setPayment(result); setNeedsLookup(false); }
    } catch (failure) { if (!signal.aborted) setError(paymentError(failure)); }
    finally { lookupLock.current = false; if (!signal.aborted) setLoading(false); }
  }
  return <AdminLayout className="admin-payments" preview={preview}>
      <div>
        {preview && <p className="em-preview">Bản xem thử · Dữ liệu minh họa, thao tác chỉ lưu trong phiên này và không gọi VNPay.</p>}
        <nav className="au-breadcrumb" aria-label="Đường dẫn"><span>Quản trị hệ thống</span><span>›</span><span>Quản trị giao dịch</span></nav>
        <section className="ad-heading"><div><h1>Quản trị giao dịch &amp; Hoàn tiền</h1><p>Tra cứu thông tin giao dịch, kiểm tra trạng thái thanh toán và thực hiện hoàn tiền khi cần thiết.</p></div></section>
        <UnresolvedVnpayNotice api={api} />
        <PaymentList api={api} onOpen={(id) => { setLookupType('payment'); setQuery(id); }} />
        <CaseQueue api={api} />
        <section className="ap-panel" aria-labelledby="ap-search-title"><h2 id="ap-search-title"><Icon name="eye" />Tra cứu giao dịch</h2>
          <form onSubmit={lookup} aria-busy={loading}>
            <fieldset className="ap-search-type" disabled={loading}><legend className="ap-sr-only">Loại mã tra cứu</legend><label><input type="radio" name="lookupType" value="reservation" checked={lookupType === 'reservation'} onChange={() => { setLookupType('reservation'); setQuery(''); setPayment(null); setError(''); setNotice(''); setModal(null); setNeedsLookup(true); }} />Tìm theo mã đặt chỗ (Reservation ID)</label><label><input type="radio" name="lookupType" value="payment" checked={lookupType === 'payment'} onChange={() => { setLookupType('payment'); setQuery(''); setPayment(null); setError(''); setNotice(''); setModal(null); setNeedsLookup(true); }} />Tìm theo mã thanh toán (Payment ID)</label></fieldset>
            <label className="ap-sr-only" htmlFor="ap-query">{lookupType === 'payment' ? 'Mã thanh toán' : 'Mã đặt chỗ'}</label><div className="ap-search-row"><div className="ap-input"><input id="ap-query" value={query} onChange={(e) => { setQuery(e.target.value); setPayment(null); setNotice(''); setError(''); setModal(null); setNeedsLookup(true); }} disabled={loading} placeholder={lookupType === 'payment' ? 'Nhập mã thanh toán (UUID)' : 'Nhập mã đặt chỗ (UUID)'} autoComplete="off" spellCheck={false} aria-describedby="ap-search-help" /><button type="button" aria-label="Xóa mã tra cứu" disabled={loading || !query} onClick={() => { setQuery(''); setPayment(null); setError(''); setNotice(''); }}>×</button></div><button className="primary" disabled={loading} type="submit">{loading ? <><span className="em-spinner" />Đang tra cứu…</> : '⌕ Tra cứu'}</button></div>
            <p className="ap-help" id="ap-search-help">Nhập chính xác mã đặt chỗ để xem thông tin giao dịch và trạng thái thanh toán.</p>
            <details className="ap-api-note"><summary>Phạm vi tra cứu</summary><p>ADMIN có thể tra cứu đơn của mọi tài khoản bằng mã đặt chỗ hoặc mã thanh toán, gồm giao dịch VNPay, miễn phí và mock.</p></details>
          </form>
        </section>
        {loading && <p role="status" className="au-message">Đang tải thông tin giao dịch…</p>}
        {error && <div role="alert" className="au-message error">{error}</div>}
        {notice && <p role="status" className="au-message">{notice}</p>}
        {!loading && !error && !payment && <div className="ap-empty"><Icon name="money" /><p>Nhập mã đặt chỗ để bắt đầu tra cứu giao dịch.</p></div>}
        {payment && <>
          <section className="ap-panel" aria-labelledby="ap-detail-title"><div className="ap-panel-title"><h2 id="ap-detail-title"><Icon name="ticket" />Thông tin giao dịch</h2><span className={`em-badge ap-status ${payment.status.toLowerCase()}`}>{statusLabels[payment.status] || payment.status}</span></div>
            <div className="ap-payment-grid"><div className="ap-payment-meta">
              <CopyId key={`p-${payment.paymentRequestId}`} label="Mã thanh toán" value={payment.paymentRequestId} /><CopyId key={`r-${payment.reservationId}`} label="Mã đặt chỗ" value={payment.reservationId} />
              <dl className="ap-data"><dt>Thời gian tạo giao dịch</dt><dd>{dateTime(payment.createdAt)}</dd><dt>Thời gian thanh toán</dt><dd>{dateTime(payment.completedAt)}</dd><dt>Phương thức thanh toán</dt><dd className="ap-provider"><span>{payment.provider === 'VNPAY' ? 'VN' : '₫'}</span>{providerLabels[payment.provider] || payment.provider || 'Chưa ghi nhận'}</dd><dt>Trạng thái</dt><dd><span className={`em-badge ap-status ${payment.status.toLowerCase()}`}>{statusLabels[payment.status] || payment.status}</span></dd><dt>Môi trường</dt><dd>{environmentLabels[payment.providerEnvironment] || payment.providerEnvironment || 'Chưa ghi nhận'}</dd><dt>Đối soát</dt><dd>{reconciliationLabels[payment.reconciliationState] || payment.reconciliationState || 'Chưa ghi nhận'}</dd><dt>Hoàn tiền</dt><dd>{refundStateLabels[payment.refundState] || payment.refundState || 'Chưa hoàn tiền'}</dd></dl>
            </div><div className="ap-payment-total"><div className="ap-payment-art"><Icon name="money" /><div><strong>{providerLabels[payment.provider] || payment.provider}</strong><p>Chi tiết thanh toán</p></div></div><dl className="ap-data"><dt>Mã tham chiếu cổng thanh toán</dt><dd>{payment.txnRef || 'Chưa ghi nhận'}</dd><dt>Tổng thanh toán</dt><dd className="ap-amount">{money(payment.amountCents)}</dd></dl><p className="ap-help">Số tiền ghi nhận từ hệ thống thanh toán.</p>{payment.failureReason && <p className="au-message error">{payment.failureReason}</p>}</div></div>
          </section>
          <section className="ap-panel" aria-labelledby="ap-actions-title"><h2 id="ap-actions-title"><Icon name="coupon" />Hành động</h2><div className="ap-actions"><article><h3><Icon name="ticket" />Mã đặt chỗ liên quan</h3><p>Xem các mã giao dịch và số tiền gắn với đặt chỗ.</p><button onClick={() => setModal('reservation')}>Xem mã đặt chỗ</button></article><article className="ap-refund-action"><h3><Icon name="money" />Hoàn tiền giao dịch</h3><p>{needsLookup ? 'Cần tra cứu lại để xác nhận trạng thái trước khi hoàn tiền tiếp.' : payment.status === 'REFUNDED' ? 'Giao dịch đã được hoàn tiền. Không thể hoàn tiền lần nữa.' : canRefund(payment) ? 'Hoàn toàn bộ số tiền qua VNPay. Vui lòng kiểm tra kỹ thông tin trước khi thực hiện.' : 'Chỉ giao dịch VNPay thanh toán thành công và có số tiền lớn hơn 0 mới được hoàn tiền.'}</p><button disabled={!canRefund(payment) || needsLookup} onClick={() => setModal('refund')}>↶ Hoàn tiền</button></article></div></section>
        </>}
      </div>
    {modal === 'refund' && <RefundDialog payment={payment} api={api} close={() => setModal(null)} uncertain={() => setNeedsLookup(true)} complete={(result) => { setPayment(result); setModal(null); setNotice(result.status === 'REFUNDED' ? 'Hoàn tiền thành công. Trạng thái các vé liên quan sẽ được cập nhật sau ít giây.' : 'Yêu cầu hoàn tiền đã được tiếp nhận và đang chờ VNPay xác nhận. Đừng gửi lại; hãy tra cứu lại sau.'); }} />}
    {modal === 'reservation' && <Dialog title="Mã đặt chỗ liên quan" close={() => setModal(null)}><dl className="au-detail"><dt>Mã đặt chỗ</dt><dd>{payment.reservationId}</dd><dt>Mã thanh toán</dt><dd>{payment.paymentRequestId}</dd><dt>Tổng thanh toán</dt><dd>{money(payment.amountCents)}</dd></dl><p className="ad-muted">Mục tra cứu giao dịch không cung cấp thông tin người mua, sự kiện hoặc danh sách vé.</p><div className="em-form-actions"><button onClick={() => setModal(null)}>Đóng</button></div></Dialog>}
  </AdminLayout>;
}

export default function AdminPayments({ preview = false }) {
  const { user } = useAuth();
  if (!preview && !user?.roles?.includes('ADMIN')) return <div className="event-management"><div className="au-empty"><h1>Không có quyền truy cập</h1><p>Chỉ Quản trị viên (ADMIN) được quản trị thanh toán và hoàn tiền.</p><Link to="/home">Về trang chủ</Link></div></div>;
  return <Workspace preview={preview} />;
}
