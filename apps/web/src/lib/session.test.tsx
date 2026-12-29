import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TOKEN_KEY, useSessionStore } from '../stores/session';
import { useSession } from './session';

const { me, login, register } = vi.hoisted(() => ({ me: vi.fn(), login: vi.fn(), register: vi.fn() }));

vi.mock('../api', () => ({
  api: { me, login, register },
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
}));

let root: Root | undefined;
let container: HTMLDivElement;
let client: QueryClient;
let session: ReturnType<typeof useSession>;

function Probe() {
  session = useSession();
  const { ready, user, token } = session;
  return <p>{ready ? `${user?.displayName ?? 'nadie'} ${token ?? 'sin-token'}` : 'cargando'}</p>;
}

async function start() {
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () => root?.render(<QueryClientProvider client={client}><Probe /></QueryClientProvider>));
  await settle();
}

/** TanStack Query delivers results on a later tick. */
async function settle() {
  await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
}

beforeEach(async () => {
  me.mockReset();
  login.mockReset();
  register.mockReset();
  window.localStorage.setItem(TOKEN_KEY, 'jwt-1');
  await useSessionStore.persist.rehydrate();
});

afterEach(async () => {
  if (root) await act(async () => root?.unmount());
  root = undefined;
  container?.remove();
  window.localStorage.clear();
  useSessionStore.setState({ token: null });
});

describe('useSession (GPW-135)', () => {
  it('restores the user of a stored token with one request', async () => {
    me.mockResolvedValue({ displayName: 'Ana' });

    await start();

    expect(me).toHaveBeenCalledOnce();
    expect(me).toHaveBeenCalledWith('jwt-1');
    expect(container.textContent).toBe('Ana jwt-1');
  });

  it('reads the user again, and a failure does not end the session (GPW-66)', async () => {
    me.mockResolvedValueOnce({ displayName: 'Ana' }).mockResolvedValueOnce({ displayName: 'Ana, con tarjeta' });
    await start();

    await act(async () => void (await session.refresh()));
    await settle();
    expect(container.textContent).toBe('Ana, con tarjeta jwt-1');

    me.mockRejectedValueOnce({ code: 'TOO_MANY_ATTEMPTS', message: 'Slow down' });
    await expect(session.refresh()).rejects.toMatchObject({ code: 'TOO_MANY_ATTEMPTS' });
    await settle();
    expect(container.textContent).toBe('Ana, con tarjeta jwt-1');
  });

  it('does not bring the user back when the answer arrives after signing out (GPW-66)', async () => {
    me.mockResolvedValueOnce({ displayName: 'Ana' });
    await start();
    let answer!: (user: unknown) => void;
    me.mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));

    const late = session.refresh();
    await act(async () => session.logout());
    answer({ displayName: 'Ana' });
    await expect(late).resolves.toBeNull();
    expect(client.getQueryData(['me', 'jwt-1'])).toBeUndefined();
  });

  it('keeps the user in TanStack Query and only the token and its state in Zustand', async () => {
    me.mockResolvedValue({ displayName: 'Ana' });

    await start();

    expect(client.getQueryData(['me', 'jwt-1'])).toEqual({ displayName: 'Ana' });
    expect(Object.keys(useSessionStore.getState()).filter((key) => typeof useSessionStore.getState()[key as 'token'] !== 'function')).toEqual(['token', 'expired']);
  });

  it('drops the token when the API rejects it', async () => {
    me.mockRejectedValue({ code: 'UNAUTHORIZED', message: 'Tu sesión expiró.' });

    await start();

    expect(container.textContent).toBe('nadie sin-token');
    expect(window.localStorage.getItem(TOKEN_KEY)).toBeNull();
  });

  it('keeps the token when the API cannot be reached, so a reload can sign in again', async () => {
    me.mockRejectedValue(new TypeError('Failed to fetch'));

    await start();

    expect(container.textContent).toBe('nadie jwt-1');
    expect(window.localStorage.getItem(TOKEN_KEY)).toBe('jwt-1');
  });

  it('signs in with the user the API returns, without asking for it again', async () => {
    window.localStorage.clear();
    useSessionStore.setState({ token: null });
    login.mockResolvedValue({ token: 'jwt-2', user: { displayName: 'Luis' } });
    await start();

    await act(async () => session.login('luis@mail.ec', 'secreta123'));
    await settle();

    expect(container.textContent).toBe('Luis jwt-2');
    expect(window.localStorage.getItem(TOKEN_KEY)).toBe('jwt-2');
    expect(me).not.toHaveBeenCalled();
  });

  it('signs up the same way', async () => {
    window.localStorage.clear();
    useSessionStore.setState({ token: null });
    register.mockResolvedValue({ token: 'jwt-3', user: { displayName: 'María' } });
    await start();

    await act(async () => session.register({ displayName: 'María', email: 'maria@mail.ec', password: 'secreta123', role: 'BUYER' } as never));
    await settle();

    expect(container.textContent).toBe('María jwt-3');
    expect(me).not.toHaveBeenCalled();
  });

  it('signs out: clears the token and forgets the user', async () => {
    me.mockResolvedValue({ displayName: 'Ana' });
    await start();

    await act(async () => session.logout());
    await settle();

    expect(container.textContent).toBe('nadie sin-token');
    expect(window.localStorage.getItem(TOKEN_KEY)).toBeNull();
    expect(client.getQueriesData({ queryKey: ['me'] }).filter(([, user]) => user !== undefined)).toEqual([]);
  });
});
