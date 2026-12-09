/**
 * Session token of the signed-in user (GPW-135). The browser owns it, so it lives in Zustand.
 * The user it belongs to is server data and lives in TanStack Query (lib/session.tsx).
 *
 * The token stays in localStorage behind the Content-Security-Policy (ADR-0004), under the same key
 * and in the same raw format as before this store, so nobody is signed out by the change.
 */
import { create } from 'zustand';
import { persist, type PersistStorage } from 'zustand/middleware';

export const TOKEN_KEY = 'live-auctions.token';

interface SessionState {
  token: string | null;
  setToken(token: string): void;
  clear(): void;
}

type StoredSession = Pick<SessionState, 'token'>;

function local(): Storage | null {
  try {
    return window.localStorage;
  } catch {
    // Storage blocked (private mode, sandboxed WebView): the session lasts until the tab closes.
    return null;
  }
}

/** Keeps the token as a plain string instead of the JSON envelope persist writes by default. */
const rawTokenStorage: PersistStorage<StoredSession> = {
  getItem: (name) => ({ state: { token: local()?.getItem(name) ?? null }, version: 0 }),
  setItem: (name, value) => {
    if (value.state.token) local()?.setItem(name, value.state.token);
    else local()?.removeItem(name);
  },
  removeItem: (name) => local()?.removeItem(name),
};

export const useSessionStore = create<SessionState>()(
  persist(
    (set) => ({
      token: null,
      setToken: (token) => set({ token }),
      clear: () => set({ token: null }),
    }),
    {
      name: TOKEN_KEY,
      storage: rawTokenStorage,
      partialize: ({ token }) => ({ token }),
    },
  ),
);

// A sign-in or sign-out in another tab changes the key there; this tab follows it.
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (event) => {
    if (event.key === TOKEN_KEY || event.key === null) void useSessionStore.persist.rehydrate();
  });
}
