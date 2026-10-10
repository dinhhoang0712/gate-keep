import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { verifyEmail } from '../api/auth';
import { useAuth } from '../context/AuthContext';

/** Target of the link in the verification email. */
export function VerifyEmailPage() {
  const [params] = useSearchParams();
  const token = params.get('token');
  const { isAuthenticated, refresh } = useAuth();
  const [state, setState] = useState<'working' | 'done' | 'failed'>('working');
  const [message, setMessage] = useState('');
  const started = useRef(false); // the token is single-use: never submit it twice (StrictMode double effects)

  useEffect(() => {
    if (!token) {
      setState('failed');
      setMessage('This link is missing its token.');
      return;
    }
    if (started.current) return;
    started.current = true;
    verifyEmail(token)
      .then(async () => {
        // The signed-in session still carries "not verified" until it is renewed.
        if (isAuthenticated) await refresh().catch(() => undefined);
        setState('done');
      })
      .catch((e: Error) => {
        setState('failed');
        setMessage(e.message);
      });
  }, [token, isAuthenticated, refresh]);

  return (
    <div className="page auth-page">
      <h1>Email verification</h1>
      {state === 'working' && <p>Verifying...</p>}
      {state === 'done' && (
        <>
          <p className="page-status success small">Your email address is verified. You can buy tickets now.</p>
          <p>
            <Link to="/">Browse events</Link>
          </p>
        </>
      )}
      {state === 'failed' && (
        <>
          <p className="page-status error small">{message || 'Verification failed.'}</p>
          <p>The link may have expired. Log in and request a new one from the banner at the top of the page.</p>
        </>
      )}
    </div>
  );
}
