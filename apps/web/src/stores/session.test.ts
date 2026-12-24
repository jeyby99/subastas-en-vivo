import { afterEach, describe, expect, it, vi } from 'vitest';
import { TOKEN_KEY, useSessionStore } from './session';

afterEach(() => {
  vi.restoreAllMocks();
  window.localStorage.clear();
  useSessionStore.setState({ token: null });
});

describe('session store (GPW-135)', () => {
  it('reads the raw token stored before this change, so nobody is signed out', async () => {
    window.localStorage.setItem(TOKEN_KEY, 'jwt-1');

    await useSessionStore.persist.rehydrate();

    expect(useSessionStore.getState().token).toBe('jwt-1');
  });

  it('stores the token raw under the same key', () => {
    useSessionStore.getState().setToken('jwt-2');

    expect(window.localStorage.getItem(TOKEN_KEY)).toBe('jwt-2');
  });

  it('removes the key when the session is cleared', () => {
    useSessionStore.getState().setToken('jwt-3');
    useSessionStore.getState().clear();

    expect(useSessionStore.getState().token).toBeNull();
    expect(window.localStorage.getItem(TOKEN_KEY)).toBeNull();
  });

  it('follows a sign-in and a sign-out made in another tab', async () => {
    window.localStorage.setItem(TOKEN_KEY, 'jwt-other-tab');
    window.dispatchEvent(new StorageEvent('storage', { key: TOKEN_KEY, newValue: 'jwt-other-tab' }));
    await Promise.resolve();
    expect(useSessionStore.getState().token).toBe('jwt-other-tab');

    window.localStorage.removeItem(TOKEN_KEY);
    window.dispatchEvent(new StorageEvent('storage', { key: TOKEN_KEY, newValue: null }));
    await Promise.resolve();
    expect(useSessionStore.getState().token).toBeNull();
  });

  it('ignores changes to other keys', async () => {
    useSessionStore.getState().setToken('jwt-4');
    window.dispatchEvent(new StorageEvent('storage', { key: 'live-auctions.ui', newValue: '{}' }));
    await Promise.resolve();

    expect(useSessionStore.getState().token).toBe('jwt-4');
  });

  it('keeps the session for this tab when the browser refuses to store it', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('Storage is full', 'QuotaExceededError');
    });
    vi.spyOn(Storage.prototype, 'removeItem').mockImplementation(() => {
      throw new DOMException('Storage is blocked', 'SecurityError');
    });

    expect(() => useSessionStore.getState().setToken('jwt-5')).not.toThrow();
    expect(useSessionStore.getState().token).toBe('jwt-5');
    expect(() => useSessionStore.getState().clear()).not.toThrow();
    expect(useSessionStore.getState().token).toBeNull();
  });

  it('ends the session when the API rejects its token, and remembers why', () => {
    useSessionStore.getState().setToken('jwt-5');

    useSessionStore.getState().expire('jwt-5');

    expect(useSessionStore.getState()).toMatchObject({ token: null, expired: true });
    expect(window.localStorage.getItem(TOKEN_KEY)).toBeNull();

    useSessionStore.getState().setToken('jwt-6');
    expect(useSessionStore.getState().expired).toBe(false);
  });

  it('keeps a newer session when a late answer rejects the previous token', () => {
    useSessionStore.getState().setToken('jwt-8');

    useSessionStore.getState().expire('jwt-7');

    expect(useSessionStore.getState()).toMatchObject({ token: 'jwt-8', expired: false });
  });
});
