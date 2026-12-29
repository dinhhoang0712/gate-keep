import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Alert, Button, EmptyState, Input, Money, DateTime, Badge, Skeleton, ErrorState, Icon } from '../../components/ui';
import { QuantityStepper } from '../../components/ui/extra';
import { useAuth } from '../../contexts/useAuth';
import { eventService } from '../../services/eventService';
import { Totals } from './OrderSummary';
import { MAX_HELD_TICKETS, couponProblem, quoteMessage, reserveMessage } from './buyLogic';

const typeId = (t) => t.ticketTypeId || t.id;
const bundleOf = (t) => t?.bundleSize || 1;
const maxQty = (t) => Math.max(1, Math.floor(MAX_HELD_TICKETS / bundleOf(t)));

/**
 * Ticket selection + server quote + coupon + holder + reserve / waitlist (PUB-03 frame).
 * Props: stickyBottom ('none' = bottom-0 + safe-area, for PublicShell; 'tabbar' = above the customer bottom tab bar), eventId, ticketTypes (GET /api/event/{id}/ticket-types), eventOpen (default true), returnTo (login redirect).
 * Mountable by the public wave on the event page; also served standalone at /checkout/new/:eventId.
 */
export default function PurchasePanel({ eventId, ticketTypes = [], eventOpen = true, returnTo, stickyBottom = 'none' }) {
  const { user, isAuthenticated } = useAuth();
  const navigate = useNavigate();
  const [selectedId, setSelectedId] = useState(() => typeId(ticketTypes.find((t) => (t.remaining ?? 0) > 0) || ticketTypes[0] || {}) || '');
  const [qty, setQty] = useState(1);
  const [couponInput, setCouponInput] = useState('');
  const [coupon, setCoupon] = useState('');
  const [quoteState, setQuoteState] = useState(null);
  const [name, setName] = useState(user?.fullName || user?.name || '');
  const [email, setEmail] = useState(user?.email || '');
  const [touched, setTouched] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [problem, setProblem] = useState(null);
  const [waitDone, setWaitDone] = useState(null);
  const lock = useRef(false);
  const [retry, setRetry] = useState(0);

  const selected = useMemo(() => ticketTypes.find((t) => typeId(t) === selectedId) || null, [ticketTypes, selectedId]);
  const bundle = bundleOf(selected);
  const needed = qty * bundle;
  const waitlistMode = Boolean(selected) && (selected.remaining ?? 0) < needed;
  const quoteKey = `${selectedId}|${qty}|${coupon}`;
  const quote = quoteState?.key === quoteKey ? quoteState : null;

  useEffect(() => {
    if (!selectedId || waitlistMode) return undefined;
    const c = new AbortController();
    (async () => {
      let couponError = '';
      try {
        let data;
        try { data = await eventService.getTicketQuote(selectedId, qty, coupon, { signal: c.signal }); }
        catch (f) {
          const cp = coupon && couponProblem(f);
          if (!cp) throw f;
          couponError = cp; // COUPON_INVALID (400): keep totals without the coupon so the buyer still sees the real price
          data = await eventService.getTicketQuote(selectedId, qty, '', { signal: c.signal });
        }
        if (![data?.grossCents, data?.discountCents, data?.totalCents].every((v) => Number.isSafeInteger(v) && v >= 0) || data.totalCents !== data.grossCents - data.discountCents) throw new Error('Báo giá từ máy chủ không hợp lệ.');
        if (!c.signal.aborted) setQuoteState({ key: quoteKey, data, couponError });
      } catch (f) { if (!c.signal.aborted) setQuoteState({ key: quoteKey, error: quoteMessage(f) }); }
    })();
    return () => c.abort();
  }, [selectedId, qty, coupon, waitlistMode, quoteKey, retry]);

  const verified = user?.emailVerified ?? user?.isEmailVerified;
  const nameErr = touched && !name.trim() ? 'Nhập họ tên người nhận vé.' : '';
  const emailErr = touched && !/^\S+@\S+\.\S+$/.test(email.trim()) ? 'Nhập email hợp lệ để nhận vé.' : '';

  const pick = (id) => { setSelectedId(id); setQty(1); setProblem(null); setWaitDone(null); setCoupon(''); setCouponInput(''); };

  async function submit() {
    if (lock.current) return; // duplicate-click guard
    setProblem(null);
    if (!isAuthenticated) { navigate('/login', { state: { from: returnTo || `/checkout/new/${eventId}` } }); return; }
    setTouched(true);
    if (!name.trim() || !/^\S+@\S+\.\S+$/.test(email.trim())) return;
    if (!waitlistMode && !quote?.data) return;
    lock.current = true; setSubmitting(true);
    try {
      const holder = { quantity: qty, holderName: name.trim(), holderEmail: email.trim() };
      if (waitlistMode) {
        const entry = await eventService.joinWaitlist(selectedId, holder);
        setWaitDone(entry || {});
      } else {
        const r = await eventService.createReservation(selectedId, { ...holder, ...(coupon ? { couponCode: coupon } : {}) });
        if (!r?.reservationId) throw new Error('Chưa xác nhận được đơn đặt chỗ. Hãy kiểm tra "Vé của tôi" trước khi đặt lại.');
        navigate(`/checkout/${encodeURIComponent(r.reservationId)}`, { state: { reservationId: r.reservationId, discountCents: r.discountCents, totalCents: r.totalCents } });
      }
    } catch (f) { setProblem(reserveMessage(f, waitlistMode)); }
    finally { lock.current = false; setSubmitting(false); }
  }

  if (!eventOpen) return <EmptyState icon="ticket" title="Sự kiện hiện không mở bán" description="Sự kiện đã đóng bán, đã kết thúc hoặc đã bị hủy." />;
  if (!ticketTypes.length) return <EmptyState icon="ticket" title="Chưa có loại vé nào" description="Ban tổ chức chưa mở bán vé cho sự kiện này." />;

  return (
    <div className="space-y-6">
      <fieldset className="space-y-3">
        <legend className="mb-1 text-lg font-bold text-ink-950">1. Chọn loại vé</legend>
        {ticketTypes.map((t) => {
          const id = typeId(t); const on = id === selectedId; const out = (t.remaining ?? 0) <= 0; const b = bundleOf(t);
          return (
            <div key={id} className={`rounded-xl border-2 p-4 transition-colors ${on ? 'border-brand-600 bg-brand-50' : 'border-ink-200 bg-surface hover:border-ink-300'}`}>
              <label className="flex min-h-11 cursor-pointer items-start gap-3">
                <input type="radio" name="ticket-type" className="mt-1.5 size-5 accent-brand-600" checked={on} onChange={() => pick(id)} />
                <span className="min-w-0 flex-1">
                  <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                    <span className="font-semibold text-ink-950 break-words">{t.name}</span>
                    {out ? <Badge tone="danger" icon="ban">Hết vé</Badge> : t.remaining <= 10 ? <Badge tone="warning" icon="alert">Còn {t.remaining} vé</Badge> : <Badge tone="success" icon="check">Còn vé</Badge>}
                    {b > 1 && <Badge tone="info" icon="users">Gói {b} vé</Badge>}
                  </span>
                  <span className="mt-1 block text-lg font-bold"><Money cents={t.priceCents} free />{b > 1 && <span className="text-sm font-normal text-ink-700"> / gói {b} vé</span>}</span>
                  {(t.validFrom || t.validUntil) && <span className="block text-xs text-ink-600">Mở bán {t.validFrom ? <DateTime value={t.validFrom} /> : '—'}{t.validUntil && <> đến <DateTime value={t.validUntil} /></>}</span>}
                  {t.maxEntries > 1 && <span className="block text-xs text-ink-600">Mỗi vé vào cổng tối đa {t.maxEntries} lượt.</span>}
                </span>
              </label>
              {on && (
                <div className="mt-3 flex flex-wrap items-center gap-3 border-t border-ink-200 pt-3 pl-8">
                  <span className="text-sm font-medium text-ink-800">Số lượng{b > 1 ? ' gói' : ''}</span>
                  <QuantityStepper label={`Số lượng ${t.name}`} value={qty} min={1} max={maxQty(t)} onChange={(n) => { setQty(n); setProblem(null); }} maxReason={`Tối đa ${MAX_HELD_TICKETS} vé mỗi lần giữ chỗ`} />
                </div>
              )}
            </div>
          );
        })}
      </fieldset>

      {selected && (
        <section className="space-y-4" aria-labelledby="buy-holder">
          <h3 id="buy-holder" className="text-lg font-bold text-ink-950">2. Thông tin người nhận vé</h3>
          <div className="grid gap-4 sm:grid-cols-2">
            <Input label="Họ và tên" required autoComplete="name" value={name} onChange={(e) => setName(e.target.value)} error={nameErr} />
            <Input label="Email nhận vé" required type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} error={emailErr} />
          </div>
          {!waitlistMode && (
            <div>
              <form className="flex items-end gap-2" onSubmit={(e) => { e.preventDefault(); setCoupon(couponInput.trim().toUpperCase()); }}>
                <Input wrapperClassName="flex-1" label="Mã giảm giá" optional value={couponInput} onChange={(e) => setCouponInput(e.target.value)} className="uppercase" autoComplete="off" />
                <Button type="submit" variant="secondary" disabled={!couponInput.trim()}>Áp dụng</Button>
                {coupon && <Button variant="ghost" onClick={() => { setCoupon(''); setCouponInput(''); }}>Bỏ mã</Button>}
              </form>
              {quote?.couponError && <p role="alert" className="mt-2 flex items-start gap-2 text-sm text-danger-800"><Icon name="alert" size={16} className="mt-0.5 shrink-0" />{quote.couponError} Giá bên dưới chưa có giảm giá.</p>}
              {coupon && quote?.data && !quote.couponError && quote.data.discountCents > 0 && <p role="status" className="mt-2 flex items-center gap-2 text-sm text-success-800"><Icon name="check" size={16} />Đã áp dụng mã {coupon}.</p>}
            </div>
          )}
        </section>
      )}

      {selected && (
        <section className="rounded-xl border border-ink-200 bg-surface p-4" aria-labelledby="buy-total" aria-live="polite">
          <h3 id="buy-total" className="mb-2 text-lg font-bold text-ink-950">{waitlistMode ? 'Đăng ký danh sách chờ' : '3. Báo giá từ máy chủ'}</h3>
          {waitlistMode ? (
            <Alert tone="warning" title={(selected.remaining ?? 0) <= 0 ? 'Loại vé này đã hết' : `Chỉ còn ${selected.remaining} vé, ít hơn số bạn chọn`}>
              Bạn có thể vào danh sách chờ cho {needed} vé. Khi có chỗ, hệ thống gửi lời mời qua email và giữ chỗ cho bạn trong thời gian giới hạn; chưa trừ tiền.
            </Alert>
          ) : !quote ? <Skeleton lines={3} label="Đang lấy báo giá" />
            : quote.error ? <ErrorState title="Chưa có báo giá" description={quote.error} onRetry={() => { setQuoteState(null); setRetry((n) => n + 1); }} />
              : <Totals grossCents={quote.data.grossCents} discountCents={quote.data.discountCents} totalCents={quote.data.totalCents} couponCode={!quote.couponError ? coupon : ''} quantity={qty} bundleSize={bundle} />}
        </section>
      )}

      {problem && (
        <Alert tone="danger" title="Chưa thực hiện được" action={problem.verify ? <Link className="font-semibold underline" to="/verify-email">Xác minh email</Link> : problem.login ? <Link className="font-semibold underline" to="/login" state={{ from: returnTo || `/checkout/new/${eventId}` }}>Đăng nhập</Link> : null}>{problem.text}</Alert>
      )}
      {waitDone && <Alert tone="success" title="Đã vào danh sách chờ">Chúng tôi sẽ gửi email khi có chỗ. Theo dõi tại <Link className="font-semibold underline" to="/me/waitlist">Danh sách chờ của tôi</Link>.</Alert>}
      {isAuthenticated && verified === false && <Alert tone="warning" title="Email chưa được xác minh">Bạn cần xác minh email trước khi đặt vé. <Link className="font-semibold underline" to="/verify-email">Xác minh ngay</Link></Alert>}

      {selected && !waitDone && (
        <div style={{ paddingBottom: stickyBottom === 'tabbar' ? undefined : 'max(0.75rem, env(safe-area-inset-bottom))' }} className={`${stickyBottom === 'tabbar' ? 'bottom-[4.75rem]' : 'bottom-0'} sticky z-10 -mx-4 border-t border-ink-200 bg-surface/95 px-4 py-3 backdrop-blur sm:static sm:mx-0 sm:border-0 sm:bg-transparent sm:!p-0`}>
          <Button size="lg" fullWidth loading={submitting} loadingLabel={waitlistMode ? 'Đang đăng ký…' : 'Đang giữ chỗ…'} onClick={submit}
            disabled={!waitlistMode && isAuthenticated && !quote?.data}
            icon={waitlistMode ? 'clock' : 'ticket'}>
            {!isAuthenticated ? 'Đăng nhập để tiếp tục' : waitlistMode ? 'Vào danh sách chờ' : 'Giữ chỗ và tiếp tục thanh toán'}
          </Button>
          {!waitlistMode && <p className="mt-2 text-center text-xs text-ink-600">Chưa trừ tiền ở bước này. Chỗ được giữ trong thời gian giới hạn.</p>}
        </div>
      )}
    </div>
  );
}
