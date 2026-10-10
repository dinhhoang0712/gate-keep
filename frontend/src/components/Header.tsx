import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

export function Header() {
  const { user, isAuthenticated, logout, isAdmin, canManage } = useAuth();
  const navigate = useNavigate();

  function handleLogout() {
    logout();
    navigate('/');
  }

  return (
    <header className="site-header">
      <div className="site-header-inner">
        <Link to="/" className="brand">
          <span className="brand-mark" aria-hidden="true">
            &#127915;
          </span>
          GateKeep
        </Link>

        <nav className="main-nav" aria-label="Main">
          <Link to="/">Events</Link>
          {isAuthenticated && <Link to="/my-tickets">My Tickets</Link>}
          <Link to="/checkin">Check-in</Link>
          {canManage && <Link to="/manage">Manage events</Link>}
          {isAdmin && <Link to="/admin/users">Users</Link>}
        </nav>

        <div className="header-actions">
          {isAuthenticated ? (
            <div className="account-controls">
              <span className="account-greeting">{user?.fullName ?? user?.email ?? 'Account'}</span>
              <button type="button" className="link-button" onClick={handleLogout}>
                Log out
              </button>
            </div>
          ) : (
            <div className="account-controls">
              <Link to="/login">Log in</Link>
              <Link to="/register" className="button-outline">
                Sign up
              </Link>
            </div>
          )}
        </div>
      </div>
    </header>
  );
}
