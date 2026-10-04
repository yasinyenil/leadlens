import { createContext, useContext } from 'react';
import type { Schemas } from '@/api/client';

export interface Auth {
  readonly user: Schemas['CurrentUser'] | null;
  /** True once the session has been probed at least once, so the guard does not redirect too early. */
  readonly sessionChecked: boolean;
  login(username: string, password: string): Promise<void>;
  logout(): Promise<void>;
  /** Asks the backend whether a session cookie is still valid. Returns false on 401. */
  refresh(): Promise<boolean>;
}

export const AuthContext = createContext<Auth | null>(null);

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) {
    throw new Error('useAuth needs an <AuthProvider>');
  }
  return auth;
}
