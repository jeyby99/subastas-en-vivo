/**
 * Session token of the signed-in user (GPW-135). The browser owns it, so it lives in Zustand.
 * The user it belongs to is server data and lives in TanStack Query (lib/session.ts).
 *
 * The token stays in localStorage behind the Content-Security-Policy (ADR-0004), under the same key
 * and in the same raw format as before this store, so nobody is signed out by the change.
 */
import { create } from 'zustand';
import { persist, type PersistStorage } from 'zustand/middleware';

export const TOKEN_KEY = 'live-auctions.token';

interface SessionState {
  token: string | null;
  /** True when the API ended the last session, so the sign-in page can say why. Not stored. */
  expired: boolean;
  setToken(token: string): void;
  clear(): void;
  /** Ends the session of a token the API rejected. A late answer about an older token changes nothing. */
  expire(token: string): void;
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

/**
 * Runs a write to localStorage. When the browser refuses it (storage full, private mode, blocked in a
 * WebView), the session still works in memory until the tab closes, instead of failing half-way.
 */
function write(change: (storage: Storage) => void) {
  const storage = local();
  if (!storage) return;
  try {
    change(storage);
  } catch {
    // Not stored: the token lives only in this tab.
  }
}

/** Keeps the token as a plain string instead of the JSON envelope persist writes by default. */
const rawTokenStorage: PersistStorage<StoredSession> = {
  getItem: (name) => ({ state: { token: local()?.getItem(name) ?? null }, version: 0 }),
  setItem: (name, value) =>
    write((storage) => {
      if (value.state.token) storage.setItem(name, value.state.token);
      else storage.removeItem(name);
    }),
  removeItem: (name) => write((storage) => storage.removeItem(name)),
};

export const useSessionStore = create<SessionState>()(
  persist(
    (set) => ({
      token: null,
      expired: false,
      setToken: (token) => set({ token, expired: false }),
      clear: () => set({ token: null, expired: false }),
      expire: (token) => set((state) => (state.token === token ? { token: null, expired: true } : state)),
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
