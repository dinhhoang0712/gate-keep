import { apiGet, apiPost } from './client';
import type { CheckinResult, CheckinStats, TimelineBucket } from './types';

export interface CheckinSubmission {
  qrPayload: string;
  /** Client-generated, unique per scan attempt - lets the server dedupe a retried submission. */
  idempotencyKey: string;
  clientCheckinAt: string;
}

export function submitCheckin(deviceKey: string, submission: CheckinSubmission): Promise<CheckinResult> {
  return apiPost<CheckinResult>('/api/checkin', submission, { deviceKey });
}

/** Offline-queue flush: results come back in request order, one per submission. */
export function submitCheckinBatch(deviceKey: string, submissions: CheckinSubmission[]): Promise<CheckinResult[]> {
  return apiPost<CheckinResult[]>('/api/checkin/batch', submissions, { deviceKey });
}

export function getCheckinTimeline(eventId: string, bucketMinutes = 15): Promise<TimelineBucket[]> {
  return apiGet<TimelineBucket[]>(`/api/checkin/events/${eventId}/timeline?bucketMinutes=${bucketMinutes}`, { auth: true });
}

export function getCheckinStats(eventId: string): Promise<CheckinStats> {
  return apiGet<CheckinStats>(`/api/checkin/events/${eventId}/stats`, { auth: true });
}
