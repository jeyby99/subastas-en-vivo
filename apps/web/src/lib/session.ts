/**
 * Session of the signed-in user (GPW-135, docs/specs/GPW-135-zustand-state.md).
 *
 * The token belongs to the browser and lives in the Zustand session store (stores/session.ts).
 * The user belongs to the server (GET /api/auth/me) and lives in TanStack Query under ['me', token],
 * so there is no copy of it that could go stale.
 */
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo } from 'react';
import { api, isApiError, type Registration, type Session, type User } from '../api';
import { useSessionStore } from '../stores/session';
import { keys } from './queries';

export interface SessionValue {
  user: User | null;
  token: string | null;
  /** False only while the user of a stored token is being loaded. */
  ready: boolean;
  login(email: string, password: string): Promise<void>;
  register(input: Registration): Promise<void>;
  logout(): void;
  /** Reads the user again. A failure leaves the session as it was. */
  refresh(): Promise<User | null>;
}

export function useSession(): SessionValue {
  const token = useSessionStore((state) => state.token);
  const setToken = useSessionStore((state) => state.setToken);
  const clear = useSessionStore((state) => state.clear);
  const client = useQueryClient();

  const me = useQuery({
    queryKey: keys.me(token ?? ''),
    queryFn: () => api.me(token ?? ''),
    enabled: Boolean(token),
    // The user only changes when the token does, and the token is part of the key.
    staleTime: Infinity,
    retry: false,
  });

  const forget = useCallback(() => {
    clear();
    client.removeQueries({ queryKey: ['me'] });
  }, [clear, client]);

  // Drop the token only when the API rejects it. After a network failure or too many requests it is kept, so a reload
  // signs the user back in once the API answers again.
  useEffect(() => {
    if (token && isApiError(me.error) && me.error.code === 'UNAUTHORIZED') forget();
  }, [forget, me.error, token]);

  const accept = useCallback(
    (session: Session) => {
      // The API already returned the user: seed the query so no GET /api/auth/me follows.
      client.setQueryData(keys.me(session.token), session.user);
      setToken(session.token);
    },
    [client, setToken],
  );

  const login = useCallback(async (email: string, password: string) => accept(await api.login(email, password)), [accept]);
  const register = useCallback(async (input: Registration) => accept(await api.register(input)), [accept]);

  const refresh = useCallback(async () => {
    if (!token) return null;
    const fresh = await api.me(token);
    // The answer can arrive after signing out: it must not bring the user back.
    if (useSessionStore.getState().token !== token) return null;
    client.setQueryData(keys.me(token), fresh);
    return fresh;
  }, [client, token]);

  const user = token ? (me.data ?? null) : null;
  const ready = !token || !me.isPending;

  return useMemo(
    () => ({ user, token, ready, login, register, logout: forget, refresh }),
    [forget, login, ready, refresh, register, token, user],
  );
}
