import { apiGet, apiPatch, apiPost } from './client';
import type { EventStatus, EventSummary, TicketType } from './types';

/** Public listing: published events that have not ended; `q` filters name/venue. */
export function listEvents(q?: string): Promise<EventSummary[]> {
  return apiGet<EventSummary[]>(`/api/event${q ? `?q=${encodeURIComponent(q)}` : ''}`);
}

/** ADMIN: every event; ORGANIZER: their own, drafts included. */
export function listManageableEvents(): Promise<EventSummary[]> {
  return apiGet<EventSummary[]>('/api/manage/events', { auth: true });
}

export function getEvent(eventId: string): Promise<EventSummary> {
  // Sent with the token when there is one so a manager can open their own draft; anonymous visitors just get public events.
  return apiGet<EventSummary>(`/api/event/${eventId}`, { auth: 'optional' });
}

export interface CreateEventInput {
  name: string;
  venue?: string;
  description?: string;
  bannerUrl?: string;
  startsAt: string;
  endsAt: string;
  /** DRAFT stays hidden until published; omitted = PUBLISHED. */
  status?: Extract<EventStatus, 'DRAFT' | 'PUBLISHED'>;
}

export function createEvent(input: CreateEventInput): Promise<EventSummary> {
  return apiPost<EventSummary>('/api/event', input, { auth: true });
}

export interface UpdateEventInput {
  name?: string;
  venue?: string;
  description?: string;
  bannerUrl?: string;
  startsAt?: string;
  endsAt?: string;
  status?: EventStatus;
}

export function updateEvent(eventId: string, input: UpdateEventInput): Promise<EventSummary> {
  return apiPatch<EventSummary>(`/api/event/${eventId}`, input, { auth: true });
}

export function listTicketTypes(eventId: string): Promise<TicketType[]> {
  return apiGet<TicketType[]>(`/api/event/${eventId}/ticket-types`, { auth: 'optional' });
}

export interface CreateTicketTypeInput {
  name: string;
  priceCents: number;
  quota: number;
  validFrom: string;
  validUntil: string;
  /** Scans allowed per ticket - a 2-day pass is 2. Omitted = 1. */
  maxEntries?: number;
  /** Tickets sold together per unit at one price (a pack of 4 = 4). Omitted = 1. */
  bundleSize?: number;
}

export function createTicketType(eventId: string, input: CreateTicketTypeInput): Promise<TicketType> {
  return apiPost<TicketType>(`/api/event/${eventId}/ticket-types`, input, { auth: true });
}
