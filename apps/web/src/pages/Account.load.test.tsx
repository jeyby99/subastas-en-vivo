import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction, Bid, User } from '../api';
import { useSessionStore } from '../stores/session';
import { Account } from './Account';

// Loading "Mi cuenta" with the real queries: only the API is replaced.
const { listAuctions, bidHistory, me } = vi.hoisted(() => ({ listAuctions: vi.fn(), bidHistory: vi.fn(), me: vi.fn() }));

vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, listAuctions, bidHistory, me } };
});

const auction: Auction = {
  id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 200,
  minimumRaise: 5, bidCount: 1, watchers: 0, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z', leaderId: 'buyer',
  winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, version: 2, createdAt: '2026-01-01T00:00:00.000Z',
};
const bid: Bid = {
  id: 'bid-1', auctionId: 'auc-1', bidderId: 'buyer', bidderName: 'Buyer', amount: 200, status: 'ACCEPTED',
  idempotencyKey: 'key-1', createdAt: '2026-01-01T00:00:00.000Z',
};
const buyer: User = {
  id: 'buyer', email: 'buyer@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER', 'SELLER'], cardVerified: true,
};
const badGateway = new Error('GET /api/auctions failed with HTTP 502');

describe('Account while its data loads or fails', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(() => {
    listAuctions.mockReset().mockResolvedValue([auction]);
    bidHistory.mockReset().mockResolvedValue([bid]);
    me.mockResolvedValue(buyer);
    useSessionStore.getState().setToken('test-token');
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    container = document.createElement('div');
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    useSessionStore.getState().clear();
  });

  async function openAccount() {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MemoryRouter>
            <Account />
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
    await vi.waitFor(() => expect(container.querySelector('h1')?.textContent).toBe('Buyer'));
  }

  const retry = () => act(async () => container.querySelector<HTMLButtonElement>('.empty button')!.click());

  it('says that the auctions did not load, instead of showing empty lists, and loads them again', async () => {
    listAuctions.mockRejectedValueOnce(badGateway);
    await openAccount();

    await vi.waitFor(() => expect(container.textContent).toContain('No pudimos cargar tus pujas ni tus subastas.'));
    expect(container.textContent).not.toContain('Todavía no has pujado.');
    expect(container.textContent).not.toContain('No has publicado artículos.');

    await retry();
    await vi.waitFor(() => expect(container.textContent).toContain('Vas ganando'));
  });

  it('says that some bids did not load when one history fails, and keeps the ones that did', async () => {
    listAuctions.mockResolvedValue([auction, { ...auction, id: 'auc-2', title: 'Lost camera' }]);
    let failing = true;
    bidHistory.mockImplementation((id: string) =>
      id === 'auc-2' && failing ? Promise.reject(badGateway) : Promise.resolve([{ ...bid, auctionId: id }]),
    );
    await openAccount();

    await vi.waitFor(() => expect(container.textContent).toContain('No pudimos cargar todas tus pujas.'));
    expect(container.textContent).toContain('Test bike');
    expect(container.textContent).not.toContain('Lost camera');

    failing = false;
    await retry();
    await vi.waitFor(() => expect(container.textContent).toContain('Lost camera'));
    expect(container.textContent).not.toContain('No pudimos cargar');
  });

  it('does not say that the buyer has no bids while the histories are still loading', async () => {
    let answer: (bids: Bid[]) => void = () => undefined;
    bidHistory.mockReturnValue(new Promise<Bid[]>((resolve) => (answer = resolve)));
    await openAccount();
    await vi.waitFor(() => expect(bidHistory).toHaveBeenCalled());

    expect(container.textContent).not.toContain('Todavía no has pujado.');

    await act(async () => answer([]));
    await vi.waitFor(() => expect(container.textContent).toContain('Todavía no has pujado.'));
  });
});
