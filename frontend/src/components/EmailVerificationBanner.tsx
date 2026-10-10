import { useState } from 'react';
import { resendVerification } from '../api/auth';
import { useAuth } from '../context/AuthContext';

/** Shown to a signed-in buyer whose email is not verified yet - the server refuses reservations until it is. */
export function EmailVerificationBanner() {
  const { user, refresh } = useAuth();
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (!user || user.emailVerified !== false) return null;

  async function run(action: () => Promise<unknown>, done: string) {
    setBusy(true);
    setNotice(null);
    try {
      await action();
      setNotice(done);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="banner" role="status">
      <span>
        Please verify <strong>{user.email}</strong> to buy tickets - we sent you a link.
      </span>
      <span className="banner-actions">
        <button type="button" className="button-outline" disabled={busy} onClick={() => run(resendVerification, 'A new link is on its way.')}>
          Resend email
        </button>
        <button type="button" className="button-outline" disabled={busy} onClick={() => run(refresh, 'Checked - if you verified, you are all set.')}>
          I have verified
        </button>
      </span>
      {notice && <span className="banner-notice">{notice}</span>}
    </div>
  );
}
