import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

/** Management console routes: signed in AND ADMIN/ORGANIZER (adminOnly: ADMIN). The server enforces this too - this only spares the dead end. */
export function ManagerRoute({ children, adminOnly = false }: { children: ReactNode; adminOnly?: boolean }) {
  const { isAuthenticated, initializing, canManage, isAdmin } = useAuth();
  const location = useLocation();

  if (initializing) return <div className="page-status">Loading...</div>;
  if (!isAuthenticated) return <Navigate to="/login" state={{ from: location }} replace />;
  if (adminOnly ? !isAdmin : !canManage) {
    return (
      <div className="page-status error">
        Your account is not allowed here. Ask a platform admin to make you an organizer (then log out and back in).
      </div>
    );
  }
  return <>{children}</>;
}
