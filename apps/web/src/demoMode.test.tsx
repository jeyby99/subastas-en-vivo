import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction } from './api/types';

// Renders the whole app in each API mode, to check what the prototype-only parts do (spec GPW-100).
(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

const apiAuction: Auction = {
  id: 'bbbbbbbb-0000-0000-0000-000000000001',
  sellerId: 'seller-1',
  sellerName: 'Ana M.',
  sellerCity: 'Quito, Ecuador',
  title: 'Cámara desde la API',
  description: 'Telemétrica de 35 mm.',
  category: 'CAMERAS',
  imageUrl: null,
  startingPrice: 60,
  currentPrice: 100,
  minimumRaise: 5,
  bidCount: 3,
  watchers: 0,
  status: 'OPEN',
  closesAt: '2099-01-01T00:00:00Z',
  leaderId: null,
  winnerBidId: null,
  outcome: 'PENDING',
  winner: null,
  finalPrice: null,
  version: 1,
  createdAt: '2026-12-01T00:00:00Z',
};

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const fetchMock = vi.fn(async (url: string) => {
  if (url === '/api/auctions') return json(200, [apiAuction]);
  if (url === `/api/auctions/${apiAuction.id}`) return json(200, apiAuction);
  return json(404, { code: 'NOT_FOUND', message: 'The auction does not exist.' });
});

let container: HTMLDivElement;
let root: Root | null = null;

async function renderApp(mode: 'mock' | 'http', path: string) {
  vi.resetModules();
  vi.stubEnv('VITE_API_MODE', mode);
  window.history.pushState({}, '', path);
  const { App } = await import('./App');
  root = createRoot(container);
  await act(async () => root!.render(<App />));
}

async function waitFor(check: () => boolean) {
  for (let i = 0; i < 100 && !check(); i++) {
    await act(() => new Promise((resolve) => setTimeout(resolve, 20)));
  }
  expect(check()).toBe(true);
}

const has = (selector: string) => container.querySelector(selector) !== null;
const text = () => container.textContent ?? '';

beforeEach(() => {
  window.localStorage.clear();
  vi.stubGlobal('fetch', fetchMock);
  fetchMock.mockClear();
  container = document.createElement('div');
  document.body.appendChild(container);
});

afterEach(() => {
  act(() => root?.unmount());
  root = null;
  container.remove();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe('mock mode (default)', () => {
  it('shows the prototype banner and the demo controls of the auction room', async () => {
    await renderApp('mock', '/subastas/auc-1');

    await waitFor(() => has('details.presenter'));
    expect(has('.demo-bar')).toBe(true);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('offers to reset the sample data on the account page', async () => {
    vi.resetModules();
    const { api } = await import('./api');
    const { DEMO_BUYER_EMAIL, DEMO_PASSWORD } = await import('./api/mock/seed');
    const session = await api.login(DEMO_BUYER_EMAIL, DEMO_PASSWORD);
    window.localStorage.setItem('live-auctions.token', session.token);

    await renderApp('mock', '/cuenta');

    await waitFor(() => text().includes('Reiniciar datos de demostración'));
  });
});

describe('http mode', () => {
  it('lists the auctions from the API without the prototype banner', async () => {
    await renderApp('http', '/subastas');

    await waitFor(() => text().includes('Cámara desde la API'));
    expect(fetchMock).toHaveBeenCalledWith('/api/auctions', expect.objectContaining({ method: 'GET' }));
    expect(has('.demo-bar')).toBe(false);
  });

  it('shows the auction from the API without the demo controls', async () => {
    await renderApp('http', `/subastas/${apiAuction.id}`);

    await waitFor(() => text().includes('Cámara desde la API'));
    expect(has('details.presenter')).toBe(false);
  });
});

describe('version on screen (GPW-197)', () => {
  it('shows the release version in the footer without a session', async () => {
    vi.stubEnv('VITE_APP_VERSION', '1.1.0-qa.300');
    await renderApp('http', '/ingresar');

    await waitFor(() => has('main h1'));
    expect(container.querySelector('footer')?.textContent).toBe('Versión 1.1.0-qa.300');
  });
});
