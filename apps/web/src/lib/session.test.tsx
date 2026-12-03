import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SessionProvider, useSession } from './session';

const me = vi.hoisted(() => vi.fn());

vi.mock('../api', () => ({
  api: { me },
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
}));

const TOKEN_KEY = 'live-auctions.token';
let root: Root | undefined;
let container: HTMLDivElement;

function Probe() {
  const { ready, user, token } = useSession();
  return <p>{ready ? `${user?.displayName ?? 'nadie'} ${token ?? 'sin-token'}` : 'cargando'}</p>;
}

async function start() {
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () => root?.render(<SessionProvider><Probe /></SessionProvider>));
}

beforeEach(() => {
  me.mockReset();
  window.localStorage.setItem(TOKEN_KEY, 'jwt-1');
});

afterEach(async () => {
  if (root) await act(async () => root?.unmount());
  root = undefined;
  container?.remove();
  window.localStorage.clear();
});

describe('SessionProvider', () => {
  it('restores the user of a stored token', async () => {
    me.mockResolvedValue({ displayName: 'Ana' });

    await start();

    expect(me).toHaveBeenCalledWith('jwt-1');
    expect(container.textContent).toBe('Ana jwt-1');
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
});
