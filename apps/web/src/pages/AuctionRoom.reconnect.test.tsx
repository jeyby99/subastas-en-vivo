// The way back online (GPW-78) with the real queries, connection hook and query client: only the API is fake.
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction } from '../api';
import { AuctionRoom } from './AuctionRoom';

const { api, server } = vi.hoisted(() => {
  const server = {
    connection: (_up: boolean): void => undefined,
    resync: (): void => undefined,
  };
  const api = {
    getAuction: vi.fn(),
    bidHistory: vi.fn(),
    placeBid: vi.fn(),
    watchConnection: (listener: (up: boolean) => void) => {
      server.connection = listener;
      return () => undefined;
    },
    watchAuction: (_id: string, onResync: () => void) => {
      server.resync = onResync;
      return () => undefined;
    },
  };
  return { api, server };
});

vi.mock('../api', () => ({
  api,
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
  isDemo: false,
}));
vi.mock('../lib/session', () => ({ useSession: () => ({ user: { id: 'buyer' }, token: 'test-token' }) }));

const auctionAt = (currentPrice: number, version: number) =>
  ({
    id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
    description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice,
    minimumRaise: 5, bidCount: 3, watchers: 18, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z',
    leaderId: 'other', winnerBidId: null, version, createdAt: '2026-01-01T00:00:00.000Z',
  }) as unknown as Auction;

/** An answer of the server that the test sends when it wants. */
function pendingAnswer<T>() {
  let send!: (value: T) => void;
  let fail!: (reason: Error) => void;
  const answer = new Promise<T>((resolve, reject) => {
    send = resolve;
    fail = reject;
  });
  return { answer, send, fail };
}

describe('AuctionRoom back online (GPW-78)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(async () => {
    api.getAuction.mockReset().mockResolvedValue(auctionAt(240, 3));
    api.bidHistory.mockReset().mockResolvedValue([]);
    api.placeBid.mockReset();
    container = document.createElement('div');
    document.body.append(container);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    // Bids do not retry here, so a failed reload is known at once.
    client.setQueryDefaults(['auctions'], { retry: false });
    root = createRoot(container);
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
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
  });

  /** Lets the query client tell the room about its last answers. */
  const flush = () => act(async () => void (await new Promise((resolve) => setTimeout(resolve, 10))));
  const drop = () => act(async () => server.connection(false));
  /** As the STOMP client does: the rooms reload and the connection listeners are told, together. */
  const comeBack = async () => {
    await act(async () => {
      server.connection(true);
      server.resync();
    });
    await flush();
  };
  const text = () => container.textContent ?? '';
  const price = () => container.querySelector('.price-xl')?.textContent;
  const canBid = () => !container.querySelector<HTMLButtonElement>('.bid-form button')!.disabled;

  it('shows the new price before it says that the price is up to date', async () => {
    const reload = pendingAnswer<Auction>();
    await drop();
    api.getAuction.mockReturnValue(reload.answer);
    await comeBack();

    expect(price()).toBe('$240');
    expect(text()).toContain('Actualizando el precio');
    expect(text()).not.toContain('El precio está actualizado');
    expect(canBid()).toBe(false);

    await act(async () => reload.send(auctionAt(300, 5)));
    await flush();
    expect(price()).toBe('$300');
    expect(text()).toContain('El precio está actualizado');
    expect(text()).not.toContain('Actualizando el precio');
    expect(canBid()).toBe(true);
  });

  it.each([
    ['the auction', () => api.getAuction.mockRejectedValue(new Error('503'))],
    ['only the bids', () => api.bidHistory.mockRejectedValue(new Error('503'))],
  ])('says so when the reload of %s fails, and bids again after a good retry', async (_what, breakServer) => {
    await drop();
    breakServer();
    await comeBack();

    expect(text()).toContain('No pudimos actualizar la subasta');
    expect(text()).not.toContain('El precio está actualizado');
    expect(canBid()).toBe(false);

    api.getAuction.mockResolvedValue(auctionAt(300, 5));
    api.bidHistory.mockResolvedValue([]);
    await act(async () => container.querySelector<HTMLButtonElement>('.toast button')!.click());
    await flush();

    expect(price()).toBe('$300');
    expect(text()).not.toContain('No pudimos actualizar la subasta');
    expect(text()).toContain('El precio está actualizado');
    expect(canBid()).toBe(true);
  });

  it.each([
    ['the auction', api.getAuction],
    ['only the bids', api.bidHistory],
  ])('waits to retry when the reload of %s goes over the request limit (GPW-226)', async (_what, request) => {
    await drop();
    request.mockRejectedValue({ code: 'TOO_MANY_REQUESTS', message: 'Wait', params: { retryAfterSeconds: 42 } });
    await comeBack();

    expect(text()).toContain('No pudimos actualizar la subasta');
    expect(container.querySelector<HTMLButtonElement>('.toast button')!.disabled).toBe(true);
  });

  it('ignores the answer of a reload when the connection dropped again', async () => {
    const first = pendingAnswer<Auction>();
    await drop();
    api.getAuction.mockReturnValue(first.answer);
    await comeBack();
    await drop();
    await act(async () => first.send(auctionAt(260, 4)));
    await flush();

    expect(text()).toContain('Sin conexión');
    expect(text()).not.toContain('El precio está actualizado');

    const second = pendingAnswer<Auction>();
    api.getAuction.mockReturnValue(second.answer);
    await comeBack();
    expect(canBid()).toBe(false);

    await act(async () => second.send(auctionAt(300, 5)));
    await flush();
    expect(price()).toBe('$300');
    expect(canBid()).toBe(true);
  });
});
