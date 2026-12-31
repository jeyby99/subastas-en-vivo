import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction, Bid, User } from '../api';
import { keys } from '../lib/queries';
import { useSessionStore } from '../stores/session';
import { AuctionRoom } from './AuctionRoom';

// Loading and reloading the room with the real queries: only the API is replaced.
const { getAuction, bidHistory, placeBid, me } = vi.hoisted(() => ({
  getAuction: vi.fn(),
  bidHistory: vi.fn(),
  placeBid: vi.fn(),
  me: vi.fn(),
}));

vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return {
    ...actual,
    isDemo: false,
    api: { ...actual.api, getAuction, bidHistory, placeBid, me, watchAuction: () => () => undefined },
  };
});

const auction: Auction = {
  id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 180,
  minimumRaise: 5, bidCount: 0, watchers: 0, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z', leaderId: null,
  winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, version: 1, createdAt: '2026-01-01T00:00:00.000Z',
};
const buyer: User = {
  id: 'buyer', email: 'buyer@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER'], cardVerified: true,
};
const firstBid: Bid = {
  id: 'bid-1', auctionId: 'auc-1', bidderId: 'rival', bidderName: 'Rival', amount: 180, status: 'ACCEPTED',
  idempotencyKey: 'key-1', createdAt: '2026-01-01T00:00:00.000Z',
};
const badGateway = new Error('GET /api/auctions/auc-1 failed with HTTP 502');
const overTheLimit = {
  code: 'TOO_MANY_REQUESTS',
  message: 'Demasiadas solicitudes. Espera 20 segundos e intenta de nuevo.',
  params: { retryAfterSeconds: 20 },
};
const notFound = { code: 'NOT_FOUND', message: 'La subasta no existe o ya no está disponible.' };

describe('AuctionRoom loading its data', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;
  let router: ReturnType<typeof createMemoryRouter>;

  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    getAuction.mockReset().mockResolvedValue(auction);
    bidHistory.mockReset().mockResolvedValue([]);
    placeBid.mockReset();
    me.mockResolvedValue(buyer);
    useSessionStore.getState().setToken('test-token');
    client = new QueryClient();
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
    useSessionStore.getState().clear();
    vi.useRealTimers();
  });

  const settle = (ms = 50) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

  async function openRoom() {
    router = createMemoryRouter([{ path: '/subastas/:id', element: <AuctionRoom /> }], {
      initialEntries: ['/subastas/auc-1'],
    });
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <RouterProvider router={router} />
        </QueryClientProvider>,
      ),
    );
    await settle();
  }

  /** What a realtime resync, a bid or a return to the tab does. */
  async function reload() {
    await act(async () => client.invalidateQueries({ queryKey: keys.auction('auc-1') }));
    await settle();
  }

  async function goToRoom(id: string) {
    await act(async () => router.navigate(`/subastas/${id}`));
    await settle();
  }

  const history = () => container.querySelector('.history')!;

  async function submitBid() {
    await act(async () => {
      container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });
    // The bid and its one automatic retry, 1 s later.
    await settle(1500);
  }

  it('keeps an open room when a reload fails', async () => {
    await openRoom();
    getAuction.mockRejectedValueOnce(badGateway);

    await reload();

    expect(container.querySelector('h1')?.textContent).toBe('Test bike');
    expect(container.querySelector('form')).not.toBeNull();
  });

  it('reuses the Idempotency-Key when the bid and the reload after it both fail', async () => {
    await openRoom();
    placeBid.mockRejectedValue(new Error('Failed to fetch'));
    getAuction.mockRejectedValueOnce(badGateway);
    await submitBid();
    await reload();

    await submitBid();

    const sent = placeBid.mock.calls.map((call) => call[3]);
    expect(sent).toHaveLength(4);
    expect(new Set(sent).size).toBe(1);
  });

  it('says how long to wait when the first load is over the request limit', async () => {
    getAuction.mockRejectedValueOnce(overTheLimit);
    await openRoom();
    expect(container.querySelector('[role="alert"]')!.textContent).toBe(overTheLimit.message);
    expect(container.querySelector('.empty button')!.textContent).toContain('Reintentar');
  });

  it('keeps "Reintentar" disabled while the wait of the request limit lasts', async () => {
    getAuction.mockRejectedValueOnce(overTheLimit);
    await openRoom();
    const button = container.querySelector<HTMLButtonElement>('.empty button')!;
    expect(button.disabled).toBe(true);
    await settle(18_000);
    expect(button.disabled).toBe(true);

    await settle(3000);
    expect(button.disabled).toBe(false);
    await act(async () => button.click());
    await settle();

    expect(container.querySelector('h1')?.textContent).toBe('Test bike');
  });

  it('announces that the bid history is over the request limit, and waits to ask again', async () => {
    client.setDefaultOptions({ queries: { retry: false } });
    bidHistory.mockRejectedValue(overTheLimit);
    await openRoom();

    expect(history().querySelector('[role="alert"]')!.textContent).toBe(overTheLimit.message);
    expect(history().querySelector('button')!.disabled).toBe(true);
  });

  it('offers to try again when the first load fails', async () => {
    getAuction.mockRejectedValueOnce(badGateway);
    await openRoom();
    expect(container.textContent).toContain('No pudimos cargar la subasta.');
    expect(container.textContent).not.toContain('no existe');

    await act(async () => container.querySelector<HTMLButtonElement>('.empty button')!.click());
    await settle();

    expect(container.querySelector('h1')?.textContent).toBe('Test bike');
  });

  it('says that the auction does not exist when the API answers NOT_FOUND', async () => {
    getAuction.mockRejectedValue(notFound);

    await openRoom();

    expect(container.textContent).toContain('Esta subasta no existe.');
    expect(container.querySelector('.empty button')).toBeNull();
  });

  it('does not say that there are no bids while the history loads', async () => {
    bidHistory.mockReturnValue(new Promise(() => undefined));

    await openRoom();

    expect(history().textContent).toContain('Cargando pujas…');
    expect(history().textContent).not.toContain('Aún no hay pujas');
  });

  it('offers to load the bid history again when it fails', async () => {
    bidHistory.mockRejectedValue(badGateway);
    await openRoom();
    // TanStack Query retries three times (1, 2 and 4 s later) before it reports the error.
    await settle(10_000);
    expect(history().textContent).toContain('No pudimos cargar las pujas.');
    expect(history().textContent).not.toContain('Aún no hay pujas');

    bidHistory.mockResolvedValue([firstBid]);
    await act(async () => history().querySelector('button')!.click());
    await settle();

    expect(history().textContent).toContain('Rival');
  });

  it('does not carry the notice of one room into another', async () => {
    getAuction.mockImplementation((id: string) =>
      Promise.resolve({ ...auction, id, title: id, bidCount: 1, leaderId: id === 'auc-2' ? buyer.id : 'rival' }),
    );
    await openRoom();
    await goToRoom('auc-2');

    // Both rooms are in the cache now, so React would reuse the same bid panel.
    await goToRoom('auc-1');

    expect(container.querySelector('h1')?.textContent).toBe('auc-1');
    expect(container.querySelector('.toast')).toBeNull();
  });
});
