// The bid on its way (GPW-231) with the real queries, store and events: only the API is fake.
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AuctionEvent, Bid } from '../api';
import { applyEvent } from '../lib/queries';
import { useLiveStore } from '../stores/live';
import { AuctionRoom } from './AuctionRoom';

const { api, server } = vi.hoisted(() => {
  const server = { connection: (_up: boolean): void => undefined };
  return {
    server,
    api: {
      getAuction: vi.fn(),
      bidHistory: vi.fn(),
      placeBid: vi.fn(),
      watchAuction: () => () => undefined,
      watchConnection: (listener: (up: boolean) => void) => {
        server.connection = listener;
        return () => undefined;
      },
    },
  };
});
vi.mock('../api', () => ({
  api,
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
  isDemo: false,
}));
const session = vi.hoisted(() => ({ cardVerified: false }));
vi.mock('../lib/session', () => ({
  useSession: () => ({ user: { id: 'buyer', cardVerified: session.cardVerified }, token: 'test-token' }),
}));

const auctionAt = (currentPrice: number, version: number, leaderId = 'other') => ({
  id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice,
  minimumRaise: 5, bidCount: 1, watchers: 18, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z',
  leaderId, winnerBidId: null, version, createdAt: '2026-01-01T00:00:00.000Z',
});
const bidOf = (bidderId: string, amount: number, idempotencyKey: string): Bid => ({
  id: `bid-${amount}`, auctionId: 'auc-1', bidderId, bidderName: 'Lucía', amount, status: 'ACCEPTED',
  idempotencyKey, createdAt: '2026-01-01T00:00:00.000Z',
});

describe('A bid on its way (GPW-231)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;
  let answer: { accept(bid: Bid): void; reject(reason: unknown): void };

  beforeEach(async () => {
    session.cardVerified = false;
    useLiveStore.setState(useLiveStore.getInitialState(), true);
    api.getAuction.mockReset().mockResolvedValue(auctionAt(240, 3));
    api.bidHistory.mockReset().mockResolvedValue([bidOf('other', 240, 'k-other')]);
    api.placeBid.mockReset().mockImplementation(
      () => new Promise((accept, reject) => (answer = { accept, reject })),
    );
    container = document.createElement('div');
    document.body.append(container);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    root = createRoot(container);
    await render();
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
  });

  async function render() {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MemoryRouter initialEntries={['/subastas/auc-1']}>
            <Routes><Route path="/subastas/:id" element={<AuctionRoom />} /></Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
    await flush();
  }
  const flush = () => act(async () => void (await new Promise((resolve) => setTimeout(resolve, 10))));
  const sendBid = async () => {
    await act(async () => container.querySelector<HTMLButtonElement>('.bid-form button')!.click());
    await flush();
  };
  const event = async (value: AuctionEvent) => {
    await act(async () => applyEvent(client, value));
    await flush();
  };
  const key = () => api.placeBid.mock.calls[0]![3] as string;
  const pending = () => container.querySelector('.bid-pending')?.textContent ?? null;
  const history = () => [...container.querySelectorAll('.history li strong')].map((item) => item.textContent);
  const price = () => container.querySelector('.price-xl')?.textContent;
  const button = () => container.querySelector<HTMLButtonElement>('.bid-form button')!;

  it('shows the bid at once as being sent, and nothing else changes', async () => {
    await sendBid();

    expect(pending()).toBe('Tú$245Enviando');
    expect(history()).toEqual(['$240']);
    expect(price()).toBe('$240');
    expect(container.querySelector('.stats')?.textContent).toContain('Pujas1');
    expect(container.textContent).not.toContain('Vas ganando');
    expect(button().disabled).toBe(true);
  });

  it('becomes a normal bid, once, when the API accepts it', async () => {
    await sendBid();
    // The reload has no answer yet: the accepted bid must not disappear while it waits.
    api.getAuction.mockReturnValue(new Promise(() => undefined));
    api.bidHistory.mockReturnValue(new Promise(() => undefined));
    await act(async () => answer.accept(bidOf('buyer', 245, key())));
    await flush();

    expect(pending()).toBeNull();
    expect(history()).toEqual(['$245', '$240']);
  });

  it('is there only once when its event arrives before the answer', async () => {
    await sendBid();
    await event({ type: 'bid', auctionId: 'auc-1', bid: bidOf('buyer', 245, key()), version: 4 });

    expect(pending()).toBeNull();
    expect(history()).toEqual(['$245', '$240']);

    api.bidHistory.mockResolvedValue([bidOf('buyer', 245, key()), bidOf('other', 240, 'k-other')]);
    await act(async () => answer.accept(bidOf('buyer', 245, key())));
    await flush();
    expect(history()).toEqual(['$245', '$240']);
  });

  it('disappears with its reason when the API rejects it, and keeps the bid that arrived meanwhile', async () => {
    await sendBid();
    await event({ type: 'bid', auctionId: 'auc-1', bid: bidOf('other', 250, 'k-rival'), version: 4 });
    api.bidHistory.mockReturnValue(new Promise(() => undefined));
    await act(async () => answer.reject({ code: 'BID_TOO_LOW', message: 'low', params: { minimum: 255 } }));
    await flush();

    expect(pending()).toBeNull();
    expect(history()).toEqual(['$250', '$240']);
    expect(container.querySelector('#bid-error')?.textContent).toBeTruthy();
    expect(button().disabled).toBe(false);
  });

  it('asks for a card only when the API does, and gives the form back after it is verified (GPW-66)', async () => {
    const register = () => container.querySelector('a[href="/cuenta/tarjeta"]');
    expect(register()).toBeNull();
    await sendBid();
    await act(async () => answer.reject({ code: 'CARD_REQUIRED', message: 'Para pujar, primero registra tu tarjeta.' }));
    await flush();

    expect(container.querySelector('.bid-bar [role="alert"]')?.textContent).toBe(
      'Para pujar, primero registra tu tarjeta. Solo se cobra si ganas.',
    );
    expect(register()?.textContent).toBe('Registrar tarjeta');
    expect(container.querySelector('.bid-form')).toBeNull();
    expect(pending()).toBeNull();
    expect(history()).toEqual(['$240']);

    session.cardVerified = true;
    await render();
    expect(register()).toBeNull();
    expect(button().disabled).toBe(false);
  });

  it('disappears with its reason when the API cannot be reached', async () => {
    api.placeBid.mockReset().mockRejectedValue(new Error('Failed to fetch'));
    await sendBid();
    expect(pending()).toContain('Enviando');

    await vi.waitFor(() => expect(container.querySelector('#bid-error')?.textContent).toBeTruthy(), { timeout: 3000 });
    expect(pending()).toBeNull();
    expect(history()).toEqual(['$240']);
  });

  it('does not stay as sent when the connection drops', async () => {
    await sendBid();
    await act(async () => server.connection(false));

    expect(pending()).toBeNull();
    expect(container.textContent).toContain('Sin conexión');
  });

  it('is still on its way after leaving the room and coming back, so it cannot be sent twice', async () => {
    await sendBid();
    await act(async () => root.unmount());
    root = createRoot(container);
    await render();

    expect(pending()).toContain('$245');
    expect(button().disabled).toBe(true);

    await act(async () => answer.accept(bidOf('buyer', 245, key())));
    await flush();
    expect(pending()).toBeNull();
    expect(button().disabled).toBe(false);
  });

  it('changes with the bid of another person without asking the API again', async () => {
    const calls = api.getAuction.mock.calls.length + api.bidHistory.mock.calls.length;
    await event({ type: 'price', auctionId: 'auc-1', currentPrice: 260, bidCount: 2, leaderId: 'other', version: 5 });
    await event({ type: 'bid', auctionId: 'auc-1', bid: bidOf('other', 260, 'k-2'), version: 5 });

    expect(price()).toBe('$260');
    expect(history()).toEqual(['$260', '$240']);
    expect(api.getAuction.mock.calls.length + api.bidHistory.mock.calls.length).toBe(calls);
    expect(useLiveStore.getState().lastEvent['auc-1']).toEqual({ type: 'bid', version: 5 });
  });
});
