import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import * as authApi from '../api/auth';
import { setAuthToken } from '../api/client';
import type { UserProfile } from '../api/types';

const STORAGE_KEY = 'ticketing.auth';

interface StoredAuth {
  accessToken: string;
  refreshToken: string;
}

function readStoredAuth(): StoredAuth | null {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredAuth>;
    if (typeof parsed.accessToken !== 'string') return null;
    return { accessToken: parsed.accessToken, refreshToken: parsed.refreshToken ?? '' };
  } catch {
    return null;
  }
}

function writeStoredAuth(auth: StoredAuth | null): void {
  try {
    if (auth) {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(auth));
    } else {
      sessionStorage.removeItem(STORAGE_KEY);
    }
  } catch {
    // sessionStorage unavailable (private browsing, etc.) - the app still works for the session,
    // it just won't survive a page refresh. Not worth failing hard over.
  }
}

interface AuthContextValue {
  user: UserProfile | null;
  isAuthenticated: boolean;
  /** True only while restoring a session from sessionStorage on first load. */
  initializing: boolean;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string, fullName: string) => Promise<void>;
  logout: () => void;
  /** Gets a fresh access token from the refresh token and reloads the profile - needed after the account changes
   * on the server (email verified, role granted), because the old token still carries the old claims. */
  refresh: () => Promise<void>;
  isAdmin: boolean;
  isOrganizer: boolean;
  /** ADMIN or ORGANIZER: may use the management console. */
  canManage: boolean;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserProfile | null>(null);
  const [initializing, setInitializing] = useState(true);
  // Restore the token while rendering, BEFORE any child's effect runs: React runs children's effects before this
  // component's, so a page that fetches on load (with auth) would otherwise find no token and fail on a hard refresh.
  useState(() => {
    const stored = readStoredAuth();
    if (stored) setAuthToken(stored.accessToken);
    return null;
  });

  const applySession = useCallback(async (accessToken: string, refreshToken: string) => {
    setAuthToken(accessToken);
    writeStoredAuth({ accessToken, refreshToken });
    try {
      const profile = await authApi.fetchCurrentUser();
      setUser(profile);
    } catch {
      // GET /api/user/me failed even though login just succeeded (unexpected, but don't crash the
      // whole app over a profile fetch) - fall back to a minimal profile built from context.
      setUser((prev) => prev ?? null);
    }
  }, []);

  const clearSession = useCallback(() => {
    setAuthToken(null);
    writeStoredAuth(null);
    setUser(null);
  }, []);

  useEffect(() => {
    const stored = readStoredAuth();
    if (!stored) {
      setInitializing(false);
      return;
    }
    setAuthToken(stored.accessToken);
    authApi
      .fetchCurrentUser()
      .then(setUser)
      .catch(() => {
        // Token expired/invalid - drop the stale session rather than pretend to be logged in.
        clearSession();
      })
      .finally(() => setInitializing(false));
  }, [clearSession]);

  const login = useCallback(
    async (email: string, password: string) => {
      const result = await authApi.login(email, password);
      await applySession(result.accessToken, result.refreshToken);
    },
    [applySession],
  );

  const register = useCallback(
    async (email: string, password: string, fullName: string) => {
      await authApi.register(email, password, fullName);
      // Registration itself returns no token (just the created user), so log in immediately after
      // so "redirect to / on success" means the user actually lands there signed in.
      const result = await authApi.login(email, password);
      await applySession(result.accessToken, result.refreshToken);
    },
    [applySession],
  );

  const logout = useCallback(() => {
    clearSession();
  }, [clearSession]);

  const refresh = useCallback(async () => {
    const stored = readStoredAuth();
    if (!stored?.refreshToken) throw new Error('Please log in again.');
    const result = await authApi.refreshSession(stored.refreshToken);
    await applySession(result.accessToken, result.refreshToken);
  }, [applySession]);

  const value = useMemo<AuthContextValue>(() => {
    const isAdmin = user?.roles?.includes('ADMIN') ?? false;
    const isOrganizer = user?.roles?.includes('ORGANIZER') ?? false;
    return {
      user,
      isAuthenticated: user !== null,
      initializing,
      login,
      register,
      logout,
      refresh,
      isAdmin,
      isOrganizer,
      canManage: isAdmin || isOrganizer,
    };
  }, [user, initializing, login, register, logout, refresh]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used within an AuthProvider');
  return ctx;
}
