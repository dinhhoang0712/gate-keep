import { apiDelete, apiGet, apiPatch, apiPost } from './client';
import type { Page, PriceQuote, ReservationResult, Ticket, TicketStatus, TransferResult, WaitlistEntry } from './types';

export interface ReserveTicketsInput {
  quantity: number;
  /** Who the ticket is for / where it is emailed - can differ from the buying account (a gift). */
  holderName: string;
  holderEmail: string;
  /** Optional discount code. */
  couponCode?: string;
}

/** Requires login: the tickets are owned by the logged-in account. */
export function reserveTickets(ticketTypeId: string, input: ReserveTicketsInput): Promise<ReservationResult> {
  return apiPost<ReservationResult>(`/api/ticket-types/${ticketTypeId}/reservations`, input, { auth: true });
}

/** What the buyer would pay, before reserving anything; a bad coupon is an ApiError(400) with the reason. */
export function quoteTickets(ticketTypeId: string, quantity: number, coupon?: string): Promise<PriceQuote> {
  const q = new URLSearchParams({ quantity: String(quantity) });
  if (coupon) q.set('coupon', coupon);
  return apiGet<PriceQuote>(`/api/ticket-types/${ticketTypeId}/quote?${q}`);
}

/** Moves the ticket to another account: the recipient gets a NEW ticket and this one stops working. */
export function transferTicket(ticketId: string, toEmail: string, holderName?: string): Promise<TransferResult> {
  return apiPost<TransferResult>(`/api/ticket/${ticketId}/transfer`, { toEmail, holderName }, { auth: true });
}

export function joinWaitlist(ticketTypeId: string, input: { quantity: number; holderName: string; holderEmail: string }): Promise<WaitlistEntry> {
  return apiPost<WaitlistEntry>(`/api/ticket-types/${ticketTypeId}/waitlist`, input, { auth: true });
}

export function listMyWaitlist(): Promise<WaitlistEntry[]> {
  return apiGet<WaitlistEntry[]>('/api/my/waitlist', { auth: true });
}

export function leaveWaitlist(entryId: string): Promise<WaitlistEntry> {
  return apiDelete<WaitlistEntry>(`/api/waitlist/${entryId}`, { auth: true });
}

/** Owner (or admin) only - anyone else gets the same 404 as for a missing ticket. */
export function getTicket(ticketId: string): Promise<Ticket> {
  return apiGet<Ticket>(`/api/ticket/${ticketId}`, { auth: true });
}

/** The logged-in buyer's own tickets, newest first. */
export function listMyTickets(page = 0, size = 10): Promise<Page<Ticket>> {
  return apiGet<Page<Ticket>>(`/api/my/tickets?page=${page}&size=${size}`, { auth: true });
}

/** Re-emails an ISSUED ticket (with its QR) to its holder. */
export function resendTicket(ticketId: string): Promise<void> {
  return apiPost<void>(`/api/ticket/${ticketId}/resend`, undefined, { auth: true });
}

export function voidTicket(ticketId: string, status: Extract<TicketStatus, 'VOID' | 'REFUNDED'>, reason: string): Promise<Ticket> {
  return apiPatch<Ticket>(`/api/ticket/${ticketId}/status`, { status, reason }, { auth: true });
}

export function listTicketsForEvent(eventId: string, page = 0, size = 20): Promise<Page<Ticket>> {
  return apiGet<Page<Ticket>>(`/api/event/${eventId}/tickets?page=${page}&size=${size}`, { auth: true });
}
