import { type ReactNode, useCallback, useEffect, useMemo, useState } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { type Schemas, api, call, hasXsrfCookie, setUnauthorizedHandler } from '@/api/client';
import { type Auth, AuthContext } from './auth-context';

/**
 * Who is signed in (ADR-0009). The session itself lives in the JSESSIONID cookie, so this only mirrors it.
 * ≈ the Angular app's AuthStore plus its 401 interceptor; a context instead of an injectable service.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Schemas['CurrentUser'] | null>(null);
  const [sessionChecked, setSessionChecked] = useState(false);
  const navigate = useNavigate();
  const location = useLocation();

  const refresh = useCallback(async () => {
    try {
      setUser(await call(api.GET('/api/v1/auth/me')));
      return true;
    } catch {
      setUser(null);
      return false;
    } finally {
      setSessionChecked(true);
    }
  }, []);

  const login = useCallback(
    async (username: string, password: string) => {
      // Login is a POST, so Spring Security wants the XSRF token with it, and the token only exists once the backend
      // has answered something. Opening /login in a fresh browser has no cookie yet; one /auth/me probe sets it.
      if (!hasXsrfCookie()) {
        await refresh();
      }
      setUser(await call(api.POST('/api/v1/auth/login', { body: { username, password } })));
      setSessionChecked(true);
    },
    [refresh],
  );

  const logout = useCallback(async () => {
    try {
      await call(api.POST('/api/v1/auth/logout'));
    } finally {
      setUser(null);
      setSessionChecked(true);
    }
  }, []);

  // A 401 from any call means the session expired: forget the user and go to the login page (S0-05).
  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
      setSessionChecked(true);
      if (location.pathname !== '/login') {
        void navigate(
          `/login?returnUrl=${encodeURIComponent(location.pathname + location.search)}`,
        );
      }
    });
    return () => setUnauthorizedHandler(() => {});
  }, [navigate, location.pathname, location.search]);

  const auth = useMemo<Auth>(
    () => ({ user, sessionChecked, login, logout, refresh }),
    [user, sessionChecked, login, logout, refresh],
  );
  return <AuthContext value={auth}>{children}</AuthContext>;
}
