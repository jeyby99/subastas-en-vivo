import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction, User } from '../api';
import { keys } from '../lib/queries';
import { useSessionStore } from '../stores/session';
import { AuctionRoom } from './AuctionRoom';

// Loading and reloading the room with the real queries: only the API is replaced.
const { getAuction, placeBid, me } = vi.hoisted(() => ({ getAuction: vi.fn(), placeBid: vi.fn(), me: vi.fn() }));

vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return {
    ...actual,
    isDemo: false,
    api: { ...actual.api, getAuction, placeBid, me, bidHistory: () => Promise.resolve([]), watchAuction: () => () => undefined },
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
const badGateway = new Error('GET /api/auctions/auc-1 failed with HTTP 502');
const notFound = { code: 'NOT_FOUND', message: 'La subasta no existe o ya no está disponible.' };

describe('AuctionRoom when the auction cannot be loaded', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    getAuction.mockReset().mockResolvedValue(auction);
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
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MemoryRouter initialEntries={['/subastas/auc-1']}>
            <Routes><Route path="/subastas/:id" element={<AuctionRoom />} /></Routes>
          </MemoryRouter>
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
});
