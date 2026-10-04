import { type ReactNode, useEffect } from 'react';
import { Navigate, useLocation } from 'react-router';
import { useAuth } from './auth-context';

/**
 * Protects every feature route. On a fresh page load nobody has probed the session yet, so this asks the backend
 * once and renders nothing until it has answered. ≈ the Angular authGuard, or `[Authorize]` with a redirect.
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { user, sessionChecked, refresh } = useAuth();
  const location = useLocation();

  useEffect(() => {
    if (!sessionChecked) {
      void refresh();
    }
  }, [sessionChecked, refresh]);

  if (user) {
    return children;
  }
  if (!sessionChecked) {
    return null;
  }
  const returnUrl = encodeURIComponent(location.pathname + location.search);
  return <Navigate to={`/login?returnUrl=${returnUrl}`} replace />;
}
