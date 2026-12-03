import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AuctionRoom } from './AuctionRoom';

const { auction, user } = vi.hoisted(() => ({
  auction: {
    id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
    description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 240,
    minimumRaise: 5, bidCount: 3, watchers: 18, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z',
    leaderId: 'other', winnerBidId: null, version: 3, createdAt: '2026-01-01T00:00:00.000Z',
  },
  user: { id: 'buyer', email: 'buyer@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER'], cardVerified: true },
}));

vi.mock('../lib/queries', () => ({
  keys: { auction: (id: string) => ['auction', id] },
  useAuction: () => ({ data: auction, isPending: false, isError: false }),
  useBidHistory: () => ({ data: [] }),
  useNow: () => Date.now(),
}));
vi.mock('../lib/session', () => ({ useSession: () => ({ user, token: 'test-token' }) }));
vi.mock('../api', () => ({ api: { placeBid: vi.fn() }, isApiError: () => false, isDemo: false }));
vi.mock('../components/AuctionCard', () => ({
  Countdown: () => <span>Countdown</span>,
  ProductThumb: () => <div>Product</div>,
  StatusBadge: () => <span>Open</span>,
}));

describe('AuctionRoom bid validation', () => {
  let root: Root | undefined;
  let container: HTMLDivElement;
  let client: QueryClient;

  afterEach(async () => {
    if (root) await act(async () => root?.unmount());
    root = undefined;
    client?.clear();
    container?.remove();
  });

  it('associates an invalid bid message with the focused amount field', async () => {
    container = document.createElement('div');
    document.body.append(container);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    root = createRoot(container);
    await act(async () => root?.render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/subastas/auc-1']}>
          <Routes><Route path="/subastas/:id" element={<AuctionRoom />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    ));

    const amount = container.querySelector<HTMLInputElement>('#bid-amount')!;
    amount.value = '1';
    await act(async () => {
      amount.dispatchEvent(new Event('input', { bubbles: true }));
      amount.dispatchEvent(new Event('change', { bubbles: true }));
      container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });

    expect(amount.getAttribute('aria-invalid')).toBe('true');
    expect(amount.getAttribute('aria-describedby')).toBe('bid-amount-error');
    expect(container.querySelector('[role="alert"]')?.textContent).toContain('$245');
  });
});
