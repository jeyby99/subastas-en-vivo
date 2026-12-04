import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, isApiError, type Registration, type Session, type User } from '../api';

const TOKEN_KEY = 'live-auctions.token';

interface SessionContextValue {
  user: User | null;
  token: string | null;
  ready: boolean;
  login(email: string, password: string): Promise<void>;
  register(input: Registration): Promise<void>;
  logout(): void;
}

const SessionContext = createContext<SessionContextValue | null>(null);

function readToken(): string | null {
  try {
    return window.localStorage.getItem(TOKEN_KEY);
  } catch {
    return null;
  }
}

export function SessionProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(readToken);
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    if (!token) {
      setUser(null);
      setReady(true);
      return;
    }
    let active = true;
    api
      .me(token)
      .then((me) => active && setUser(me))
      .catch((error) => {
        // Drop the token only when the API rejects it. After a network failure it is kept, so a
        // reload signs the user back in once the API answers again.
        if (!active || !isApiError(error)) return;
        window.localStorage.removeItem(TOKEN_KEY);
        setToken(null);
      })
      .finally(() => active && setReady(true));
    return () => {
      active = false;
    };
  }, [token]);

  const accept = useCallback((session: Session) => {
    window.localStorage.setItem(TOKEN_KEY, session.token);
    setToken(session.token);
    setUser(session.user);
  }, []);

  const value = useMemo<SessionContextValue>(
    () => ({
      user,
      token,
      ready,
      login: async (email, password) => accept(await api.login(email, password)),
      register: async (input) => accept(await api.register(input)),
      logout: () => {
        window.localStorage.removeItem(TOKEN_KEY);
        setToken(null);
        setUser(null);
      },
    }),
    [accept, ready, token, user],
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionContextValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession must be used inside SessionProvider');
  return value;
}
