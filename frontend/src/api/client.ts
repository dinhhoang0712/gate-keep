/**
 * Small typed fetch wrapper. There is no API gateway in this rearchitecture (see
 * ticketing-platform's SecurityConfig) - the frontend calls each backend app directly on its own
 * port. `baseUrl` on each request defaults to {@link TICKETING_SERVICE_URL}; auth.ts passes
 * {@link USER_SERVICE_URL} explicitly for the two user-service endpoints it calls.
 */

export const USER_SERVICE_URL = import.meta.env.VITE_USER_SERVICE_URL || 'http://localhost:8087';
export const TICKETING_SERVICE_URL = import.meta.env.VITE_TICKETING_SERVICE_URL || 'http://localhost:8091';

/** Thrown for any non-2xx response. `status` lets callers branch (e.g. redirect to /login on 401). */
export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

let authToken: string | null = null;

/** Set (or clear, with null) the bearer token attached to every `auth: true` request. */
export function setAuthToken(token: string | null): void {
  authToken = token;
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  /** true: attach `Authorization: Bearer <token>` and throw ApiError(401) up front if there is no token.
   * 'optional': attach it when there is one, otherwise call anonymously (public endpoints that show a manager more). */
  auth?: boolean | 'optional';
  /** Which app to call - defaults to TICKETING_SERVICE_URL; auth.ts passes USER_SERVICE_URL. */
  baseUrl?: string;
  /** Attach `X-Device-Key` - the check-in endpoints' device credential, a separate trust boundary
   * from `auth` (a JWT identifies a user-service account; this identifies a scanning device, see
   * ticketing-platform's CheckinController). */
  deviceKey?: string;
  signal?: AbortSignal;
}

/**
 * The two backend apps this frontend talks to shape error bodies slightly differently:
 *   - ticketing-platform: shared.web.error.ErrorResponse -> { status, error, message, ... }
 *   - user-service: { message, details: string[], ... }
 * This extracts a human-readable message across both shapes, plus a generic fallback for anything
 * else (e.g. an HTML error page from a misrouted request).
 */
function extractErrorMessage(data: unknown, fallback: string): string {
  if (data && typeof data === 'object') {
    const record = data as Record<string, unknown>;
    if (typeof record.detail === 'string' && record.detail.trim()) return record.detail;
    if (typeof record.message === 'string' && record.message.trim()) {
      if (Array.isArray(record.details) && record.details.length > 0) {
        return `${record.message}: ${record.details.join('; ')}`;
      }
      return record.message;
    }
    if (typeof record.error === 'string' && record.error.trim()) return record.error;
  }
  return fallback;
}

function safeJsonParse(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, auth = false, baseUrl = TICKETING_SERVICE_URL, deviceKey, signal } = options;

  if (auth === true && !authToken) {
    throw new ApiError(401, 'You must be logged in to do that.');
  }

  const headers: Record<string, string> = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth && authToken) headers.Authorization = `Bearer ${authToken}`;
  if (deviceKey) headers['X-Device-Key'] = deviceKey;

  let response: Response;
  try {
    response = await fetch(`${baseUrl}${path}`, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal,
    });
  } catch (networkError) {
    if (networkError instanceof DOMException && networkError.name === 'AbortError') {
      throw networkError;
    }
    throw new ApiError(0, 'Could not reach the server. Please check your connection and try again.');
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  const data = text ? safeJsonParse(text) : undefined;

  if (!response.ok) {
    throw new ApiError(response.status, extractErrorMessage(data, `Request failed (${response.status})`));
  }

  return data as T;
}

/** Authenticated file download (CSV exports): returns the body as a Blob so it can be saved. */
export async function apiDownload(path: string, baseUrl = TICKETING_SERVICE_URL): Promise<Blob> {
  if (!authToken) {
    throw new ApiError(401, 'You must be logged in to do that.');
  }
  let response: Response;
  try {
    response = await fetch(`${baseUrl}${path}`, { headers: { Authorization: `Bearer ${authToken}` } });
  } catch {
    throw new ApiError(0, 'Could not reach the server. Please check your connection and try again.');
  }
  if (!response.ok) {
    const text = await response.text();
    throw new ApiError(response.status, extractErrorMessage(text ? safeJsonParse(text) : undefined, `Request failed (${response.status})`));
  }
  return response.blob();
}

export function apiGet<T>(path: string, options: Omit<RequestOptions, 'method' | 'body'> = {}): Promise<T> {
  return request<T>(path, { ...options, method: 'GET' });
}

export function apiPost<T>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}): Promise<T> {
  return request<T>(path, { ...options, method: 'POST', body });
}

export function apiPut<T>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}): Promise<T> {
  return request<T>(path, { ...options, method: 'PUT', body });
}

export function apiPatch<T>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}): Promise<T> {
  return request<T>(path, { ...options, method: 'PATCH', body });
}

export function apiDelete<T>(path: string, options: Omit<RequestOptions, 'method' | 'body'> = {}): Promise<T> {
  return request<T>(path, { ...options, method: 'DELETE' });
}
