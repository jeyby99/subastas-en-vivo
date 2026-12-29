import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import { Account } from './Account';

const { auctions, useClosingFallback } = vi.hoisted(() => ({
  auctions: [
    {
      id: 'auc-1', sellerId: 'buyer', sellerName: 'Buyer', sellerCity: 'Quito', title: 'Bike', description: '',
      category: 'BIKES', imageUrl: null, startingPrice: 100, currentPrice: 100, minimumRaise: 5, bidCount: 0,
      watchers: 0, status: 'OPEN', closesAt: new Date(Date.now() - 60_000).toISOString(), leaderId: null,
      winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, paymentStatus: null, version: 1,
      createdAt: '2026-12-01T00:00:00.000Z',
    },
  ],
  useClosingFallback: vi.fn(),
}));

vi.mock('../lib/queries', () => ({
  isStoredCopy: () => false,
  keys: { auctions: ['auctions'], bids: (id: string) => ['auctions', id, 'bids'] },
  useAuctions: () => ({ data: auctions }),
  useNow: () => Date.now(),
  useClosingFallback,
}));
vi.mock('../lib/session', () => ({
  useSession: () => ({
    user: { id: 'buyer', email: 'b@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER'], cardVerified: true },
    ready: true,
    logout: vi.fn(),
  }),
}));
vi.mock('../api', () => ({ api: { bidHistory: () => Promise.resolve([]) }, isDemo: false }));

describe('Account', () => {
  it('asks the server again for auctions stuck in Closing, since this page receives no realtime events', async () => {
    const container = document.createElement('div');
    const root = createRoot(container);
    await act(async () =>
      root.render(
        <QueryClientProvider client={new QueryClient()}>
          <MemoryRouter>
            <Account />
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );

    expect(useClosingFallback).toHaveBeenCalledWith(auctions, expect.any(Number), ['auctions']);
    expect(container.textContent).toContain('Cerrando…');
    await act(async () => root.unmount());
  });
});
