import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { createCoupon, listCoupons, setCouponActive } from '../../api/manage';
import type { Coupon, CouponKind, TicketType } from '../../api/types';
import { formatDateTime, formatVnd } from '../../utils/format';

export function CouponsTab({ eventId, ticketTypes }: { eventId: string; ticketTypes: TicketType[] }) {
  const [coupons, setCoupons] = useState<Coupon[]>([]);
  const [code, setCode] = useState('');
  const [type, setType] = useState<CouponKind>('PERCENT');
  const [value, setValue] = useState(10);
  const [ticketTypeId, setTicketTypeId] = useState('');
  const [max, setMax] = useState('');
  const [until, setUntil] = useState('');
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    listCoupons(eventId).then(setCoupons).catch((e: Error) => setError(e.message));
  }, [eventId]);
  useEffect(load, [load]);

  async function add(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await createCoupon(eventId, {
        code,
        type,
        value: type === 'FIXED' ? Math.round(value * 100) : value, // FIXED is entered in VND, stored in 1/100 dong
        ticketTypeId: ticketTypeId || undefined,
        maxRedemptions: max ? Number(max) : undefined,
        validUntil: until ? new Date(until).toISOString() : undefined,
      });
      setCode('');
      load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  async function toggle(c: Coupon) {
    try {
      await setCouponActive(eventId, c.couponId, !c.active);
      load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  const typeName = (id: string | null) => (id ? ticketTypes.find((t) => t.ticketTypeId === id)?.name ?? 'one ticket type' : 'all ticket types');

  return (
    <div>
      <table className="table">
        <thead>
          <tr><th>Code</th><th>Discount</th><th>Applies to</th><th>Used</th><th>Until</th><th /></tr>
        </thead>
        <tbody>
          {coupons.map((c) => (
            <tr key={c.couponId} className={c.active ? '' : 'muted'}>
              <td><code>{c.code}</code></td>
              <td>{c.type === 'PERCENT' ? `${c.value}%` : `${formatVnd(c.value)} off each`}</td>
              <td>{typeName(c.ticketTypeId)}</td>
              <td>{c.redeemedCount}{c.maxRedemptions ? ` / ${c.maxRedemptions}` : ''}</td>
              <td>{c.validUntil ? formatDateTime(c.validUntil) : '-'}</td>
              <td><button type="button" className="button-outline" onClick={() => toggle(c)}>{c.active ? 'Deactivate' : 'Activate'}</button></td>
            </tr>
          ))}
        </tbody>
      </table>
      {coupons.length === 0 && <p>No coupons yet.</p>}

      <h2>New coupon</h2>
      <form onSubmit={add} className="form">
        <label>Code <input value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} required minLength={3} maxLength={40} placeholder="EARLYBIRD" /></label>
        <label>
          Type
          <select value={type} onChange={(e) => setType(e.target.value as CouponKind)}>
            <option value="PERCENT">Percentage off</option>
            <option value="FIXED">Fixed amount off each ticket</option>
          </select>
        </label>
        <label>{type === 'PERCENT' ? 'Percent (1-100; 100 = free)' : 'Amount off (VND)'} <input type="number" min={1} max={type === 'PERCENT' ? 100 : undefined} value={value} onChange={(e) => setValue(Number(e.target.value))} /></label>
        <label>
          Applies to
          <select value={ticketTypeId} onChange={(e) => setTicketTypeId(e.target.value)}>
            <option value="">All ticket types</option>
            {ticketTypes.map((t) => <option key={t.ticketTypeId} value={t.ticketTypeId}>{t.name}</option>)}
          </select>
        </label>
        <label>Max redemptions (blank = unlimited) <input type="number" min={1} value={max} onChange={(e) => setMax(e.target.value)} /></label>
        <label>Valid until (optional) <input type="datetime-local" value={until} onChange={(e) => setUntil(e.target.value)} /></label>
        <button type="submit">Create coupon</button>
      </form>
      {error && <p className="error">{error}</p>}
    </div>
  );
}
