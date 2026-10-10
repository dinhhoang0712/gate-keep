import { apiGet, apiPatch, apiPost, USER_SERVICE_URL } from './client';
import type { AdminUser, LoginResult, Page, UserProfile } from './types';

export function login(email: string, password: string): Promise<LoginResult> {
  return apiPost<LoginResult>('/api/user/login', { email, password }, { baseUrl: USER_SERVICE_URL });
}

export function register(email: string, password: string, fullName: string): Promise<UserProfile> {
  return apiPost<UserProfile>('/api/user/register', { email, password, fullName }, { baseUrl: USER_SERVICE_URL });
}

export function refreshSession(refreshToken: string): Promise<LoginResult> {
  return apiPost<LoginResult>('/api/user/refresh', { refreshToken }, { baseUrl: USER_SERVICE_URL });
}

export function fetchCurrentUser(): Promise<UserProfile> {
  return apiGet<UserProfile>('/api/user/me', { auth: true, baseUrl: USER_SERVICE_URL });
}

export function verifyEmail(token: string): Promise<void> {
  return apiPost<void>('/api/user/email/verify', { token }, { baseUrl: USER_SERVICE_URL });
}

export function resendVerification(): Promise<void> {
  return apiPost<void>('/api/user/email/verify/resend', undefined, { auth: true, baseUrl: USER_SERVICE_URL });
}

export function forgotPassword(email: string): Promise<void> {
  return apiPost<void>('/api/user/password/forgot', { email }, { baseUrl: USER_SERVICE_URL });
}

export function resetPassword(token: string, newPassword: string): Promise<void> {
  return apiPost<void>('/api/user/password/reset', { token, newPassword }, { baseUrl: USER_SERVICE_URL });
}

/** ADMIN only. */
export function listUsers(page = 0, size = 20): Promise<Page<AdminUser>> {
  return apiGet<Page<AdminUser>>(`/api/user/admin/users?page=${page}&size=${size}`, { auth: true, baseUrl: USER_SERVICE_URL });
}

/** ADMIN only: replaces the account's whole role set (USER, ORGANIZER, ADMIN). */
export function setUserRoles(userId: string, roles: string[]): Promise<AdminUser> {
  return apiPatch<AdminUser>(`/api/user/admin/users/${userId}/roles`, { roles }, { auth: true, baseUrl: USER_SERVICE_URL });
}
