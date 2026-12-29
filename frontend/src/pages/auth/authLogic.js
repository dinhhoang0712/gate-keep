import { useEffect, useState } from 'react';
import { describeIdentityError, retryAfterSeconds } from '../../utils/identityErrors';
import { userService } from '../../services/userService';
import { authService } from '../../services/authService';
import { useAuth } from '../../contexts/useAuth';

export const codePointLength = (value) => Array.from(value).length;
export const PASSWORD_HINT = 'Từ 8 đến 128 ký tự.';
export const isEmail = (value) => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim());

/** Only same-origin absolute paths are accepted as a post-login destination (no open redirect). */
export function safeDestination(value, fallback = '/home') {
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') && !value.startsWith('/login') ? value : fallback;
}

/** Normalised view of a failed identity call: Vietnamese text + the server's own message/status so nothing is hidden. */
export function toFailure(error, overrides) {
  const status = error?.response?.status ?? null;
  const serverMessage = error?.response?.data?.message || null;
  return {
    status,
    text: describeIdentityError(error, overrides),
    serverMessage: serverMessage && status ? serverMessage : null,
    details: Array.isArray(error?.response?.data?.details) ? error.response.data.details : [],
    retryAfter: status === 429 ? retryAfterSeconds(error) : null,
    offline: !status,
  };
}

/** Counts down from `seconds`; `start(n)` restarts it. Used for 429 Retry-After. */
export function useCooldown() {
  const [left, setLeft] = useState(0);
  useEffect(() => {
    if (left <= 0) return undefined;
    const t = setTimeout(() => setLeft((s) => s - 1), 1000);
    return () => clearTimeout(t);
  }, [left]);
  return [left, setLeft];
}

export function useResendVerification() {
  const [state, setState] = useState({ busy: false, sent: false, failure: null });
  const [cooldown, setCooldown] = useCooldown();
  const resend = async () => {
    setState({ busy: true, sent: false, failure: null });
    try {
      await userService.resendVerificationEmail();
      setState({ busy: false, sent: true, failure: null });
      setCooldown(30);
    } catch (err) {
      const f = toFailure(err, { 400: 'Không thể gửi lại email xác minh lúc này.' });
      setState({ busy: false, sent: false, failure: f });
      if (f.status === 429) setCooldown(f.retryAfter || 30);
    }
  };
  return { ...state, cooldown, resend };
}

/** "Tôi đã xác minh": re-read /me and rotate tokens, because email_verified is a JWT claim. */
export function useRecheckVerification(onVerified) {
  const { login } = useAuth();
  const [state, setState] = useState({ busy: false, stillUnverified: false, failure: null });
  const recheck = async () => {
    setState({ busy: true, stillUnverified: false, failure: null });
    try {
      const { user, accessToken, refreshToken } = await authService.refreshWithProfile();
      if (user?.emailVerified) {
        login(user, accessToken, refreshToken);
        setState({ busy: false, stillUnverified: false, failure: null });
        onVerified?.(user);
      } else {
        setState({ busy: false, stillUnverified: true, failure: null });
      }
    } catch (err) {
      setState({ busy: false, stillUnverified: false, failure: toFailure(err) });
    }
  };
  return { ...state, recheck };
}

