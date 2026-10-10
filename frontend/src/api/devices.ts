import { apiGet, apiPatch, apiPost } from './client';
import type { Device, RegisteredDevice } from './types';

/** An organizer must bind a device to one of their events; only an ADMIN may leave eventId empty. */
export function registerDevice(label: string, eventId?: string): Promise<RegisteredDevice> {
  return apiPost<RegisteredDevice>('/api/checkin/devices', { label, eventId: eventId ?? null }, { auth: true });
}

export function listDevices(eventId: string): Promise<Device[]> {
  return apiGet<Device[]>(`/api/checkin/devices?eventId=${eventId}`, { auth: true });
}

export function revokeDevice(deviceId: string): Promise<Device> {
  return apiPatch<Device>(`/api/checkin/devices/${deviceId}/revoke`, undefined, { auth: true });
}
