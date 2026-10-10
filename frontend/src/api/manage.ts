import { apiDownload, apiGet, apiPatch, apiPost } from './client';
import type { Coupon, CouponKind, EventReport, Ticket } from './types';

export interface CreateCouponInput {
  code: string;
  type: CouponKind;
  /** PERCENT: 1..100. FIXED: cents off each ticket unit. */
  value: number;
  ticketTypeId?: string;
  maxRedemptions?: number;
  validFrom?: string;
  validUntil?: string;
}

export function listCoupons(eventId: string): Promise<Coupon[]> {
  return apiGet<Coupon[]>(`/api/manage/events/${eventId}/coupons`, { auth: true });
}

export function createCoupon(eventId: string, input: CreateCouponInput): Promise<Coupon> {
  return apiPost<Coupon>(`/api/manage/events/${eventId}/coupons`, input, { auth: true });
}

export function setCouponActive(eventId: string, couponId: string, active: boolean): Promise<Coupon> {
  return apiPatch<Coupon>(`/api/manage/events/${eventId}/coupons/${couponId}`, { active }, { auth: true });
}

export interface GuestInput {
  name: string;
  email: string;
}

/** Complimentary tickets for a guest list - no payment; each guest is emailed their QR. */
export function inviteGuests(eventId: string, ticketTypeId: string, guests: GuestInput[]): Promise<Ticket[]> {
  return apiPost<Ticket[]>(`/api/manage/events/${eventId}/guests`, { ticketTypeId, guests }, { auth: true });
}

export function getEventReport(eventId: string): Promise<EventReport> {
  return apiGet<EventReport>(`/api/manage/events/${eventId}/report`, { auth: true });
}

/** Downloads a CSV export through the browser (the request needs the bearer token, so not a plain link). */
export async function downloadCsv(eventId: string, kind: 'attendees' | 'payments'): Promise<void> {
  const blob = await apiDownload(`/api/manage/events/${eventId}/${kind}.csv`);
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `${kind}-${eventId}.csv`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}
