import { useState } from 'react';
import { useAuth } from '../../contexts/useAuth';
import { userService } from '../../services/userService';

export function useSignOut() {
  const { logout } = useAuth();
  const [busy, setBusy] = useState(false);
  const run = async () => {
    if (busy) return;
    setBusy(true);
    try { await userService.logout(); } catch { /* local sign-out must complete even when the server is unreachable */ }
    finally { logout(); window.location.replace(sessionStorage.getItem('logout_notice') ? '/login' : '/'); }
  };
  return [busy, run];
}
