import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { forgotPassword } from '../api/auth';

export function ForgotPasswordPage() {
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await forgotPassword(email);
      setSent(true); // always the same answer: the server does not reveal whether the address has an account
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <div className="page auth-page">
      <h1>Forgot your password?</h1>
      {sent ? (
        <p className="page-status success small">If that address has an account, a reset link is on its way.</p>
      ) : (
        <form className="auth-form" onSubmit={handleSubmit}>
          <label htmlFor="email">Email</label>
          <input id="email" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
          {error && <p className="page-status error small">{error}</p>}
          <button type="submit">Send reset link</button>
        </form>
      )}
      <p className="auth-switch">
        <Link to="/login">Back to log in</Link>
      </p>
    </div>
  );
}
