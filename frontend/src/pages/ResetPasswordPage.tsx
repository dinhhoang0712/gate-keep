import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { resetPassword } from '../api/auth';

/** Target of the link in the password-reset email. */
export function ResetPasswordPage() {
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const [password, setPassword] = useState('');
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await resetPassword(token, password);
      setDone(true);
    } catch (err) {
      setError((err as Error).message);
    }
  }

  if (!token) return <div className="page-status error">This reset link is missing its token.</div>;

  return (
    <div className="page auth-page">
      <h1>Choose a new password</h1>
      {done ? (
        <p className="page-status success small">
          Password changed. <Link to="/login">Log in</Link>
        </p>
      ) : (
        <form className="auth-form" onSubmit={handleSubmit}>
          <label htmlFor="pw">New password (at least 8 characters)</label>
          <input id="pw" type="password" minLength={8} required autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} />
          {error && <p className="page-status error small">{error}</p>}
          <button type="submit">Change password</button>
        </form>
      )}
    </div>
  );
}
