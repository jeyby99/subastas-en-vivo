import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction, User } from '../api';
import { useSessionStore } from '../stores/session';
import { Account } from './Account';

// Loading "Mi cuenta" with the real queries: only the API is replaced.
const { listAuctions, auctionsBidOn, me } = vi.hoisted(() => ({ listAuctions: vi.fn(), auctionsBidOn: vi.fn(), me: vi.fn() }));

vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, listAuctions, auctionsBidOn, me } };
});

const auction: Auction = {
  id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 200,
  minimumRaise: 5, bidCount: 1, watchers: 0, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z', leaderId: 'buyer',
  winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, version: 2, createdAt: '2026-01-01T00:00:00.000Z',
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
    auctionsBidOn.mockReset().mockResolvedValue(['auc-1']);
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

  it('says that the bids did not load, keeps the auctions that the person sells, and loads the bids again', async () => {
    listAuctions.mockResolvedValue([auction, { ...auction, id: 'auc-2', sellerId: 'buyer', title: 'My camera' }]);
    auctionsBidOn.mockRejectedValueOnce(new Error('The GraphQL query failed: Something went wrong.'));
    await openAccount();

    await vi.waitFor(() => expect(container.textContent).toContain('No pudimos cargar todas tus pujas.'));
    expect(container.textContent).toContain('My camera');
    expect(container.textContent).not.toContain('Test bike');
    expect(container.textContent).not.toContain('Todavía no has pujado.');

    await retry();
    await vi.waitFor(() => expect(container.textContent).toContain('Test bike'));
    expect(container.textContent).not.toContain('No pudimos cargar');
  });

  it.each([2, 20])('asks for the bids once with %i auctions, and shows only the ones where the person bid (GPW-156)', async (count) => {
    listAuctions.mockResolvedValue(Array.from({ length: count }, (_, i) => ({ ...auction, id: `auc-${i}`, title: `Item ${i}.` })));
    auctionsBidOn.mockResolvedValue(['auc-1', 'an-auction-that-is-not-in-the-list']);
    await openAccount();

    await vi.waitFor(() => expect(container.textContent).toContain('Item 1.'));
    expect(container.querySelectorAll('.rows li')).toHaveLength(1);
    expect(auctionsBidOn).toHaveBeenCalledExactlyOnceWith('buyer');
  });

  it('shows the auction of a bid that the person has just placed, although the page was open a second ago', async () => {
    client.setDefaultOptions({ queries: { staleTime: 5_000, retry: false } }); // the ones of the app
    auctionsBidOn.mockResolvedValueOnce([]);
    await openAccount();
    await vi.waitFor(() => expect(container.textContent).toContain('Todavía no has pujado.'));

    await act(async () => root.render(null));
    await openAccount();

    await vi.waitFor(() => expect(container.textContent).toContain('Test bike'));
  });

  it('does not say that the buyer has no bids while they are still loading', async () => {
    let answer: (ids: string[]) => void = () => undefined;
    auctionsBidOn.mockReturnValue(new Promise<string[]>((resolve) => (answer = resolve)));
    await openAccount();
    await vi.waitFor(() => expect(auctionsBidOn).toHaveBeenCalled());

    expect(container.textContent).not.toContain('Todavía no has pujado.');

    await act(async () => answer([]));
    await vi.waitFor(() => expect(container.textContent).toContain('Todavía no has pujado.'));
  });
});
