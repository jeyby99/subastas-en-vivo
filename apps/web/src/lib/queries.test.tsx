import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import type { Auction, AuctionEvent } from '../api';
import {
  applyEvent, CLOSING_FALLBACK_MS, keys, readAuction, readAuctions, useClosingFallback, useWatchAuction,
} from './queries';

const { watchAuction, stop, getAuction, listAuctions } = vi.hoisted(() => {
  const stop = vi.fn();
  return {
    stop,
    watchAuction: vi.fn((_id: string, _onResync: () => void) => stop),
    getAuction: vi.fn(),
    listAuctions: vi.fn(),
  };
});

vi.mock('../api', () => ({ api: { watchAuction, getAuction, listAuctions }, isDemo: false }));

function Room({ id }: { id: string }) {
  useWatchAuction(id);
  return null;
}

describe('useWatchAuction', () => {
  it('watches the auction while mounted and reloads the auction and its bids on resync', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const container = document.createElement('div');
    const root = createRoot(container);

    await act(async () => root.render(<QueryClientProvider client={client}><Room id="a1" /></QueryClientProvider>));
    expect(watchAuction).toHaveBeenCalledWith('a1', expect.any(Function));

    watchAuction.mock.calls[0][1]();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: keys.auction('a1') });
    expect(keys.bids('a1').slice(0, 2)).toEqual([...keys.auction('a1')]);

    await act(async () => root.unmount());
    expect(stop).toHaveBeenCalledTimes(1);
  });
});

const NOW = Date.parse('2026-12-09T15:00:00Z');

function auction(overrides: Partial<Auction> = {}): Auction {
  return {
    id: 'a1', sellerId: 's', sellerName: 'S', sellerCity: 'Quito', title: 'Bike', description: '', category: 'BIKES',
    imageUrl: null, startingPrice: 100, currentPrice: 260, minimumRaise: 5, bidCount: 2, watchers: 0, status: 'OPEN',
    closesAt: new Date(NOW - 1000).toISOString(), leaderId: 'ana', winnerBidId: null, outcome: 'PENDING', winner: null,
    finalPrice: null, paymentStatus: null, version: 4, createdAt: new Date(NOW - 3_600_000).toISOString(), ...overrides,
  };
}

const closedEvent = (overrides: Partial<Extract<AuctionEvent, { type: 'status' }>> = {}): AuctionEvent => ({
  type: 'status', auctionId: 'a1', status: 'CLOSED', outcome: 'PENDING', winnerBidId: 'b9',
  winner: { id: 'ana', displayName: 'Ana' }, finalPrice: 260, paymentStatus: 'PENDING', version: 5, ...overrides,
});

describe('applyEvent with a status event', () => {
  function seeded() {
    const client = new QueryClient();
    client.setQueryData(keys.auction('a1'), auction());
    client.setQueryData(keys.auctions, [auction()]);
    return client;
  }

  it('copies the outcome, winner, final price and payment status into the auction and the list', () => {
    const client = seeded();
    applyEvent(client, closedEvent());
    const expected = {
      status: 'CLOSED', outcome: 'PENDING', winnerBidId: 'b9', winner: { id: 'ana', displayName: 'Ana' },
      finalPrice: 260, paymentStatus: 'PENDING', version: 5,
    };
    expect(client.getQueryData<Auction>(keys.auction('a1'))).toMatchObject(expected);
    expect(client.getQueryData<Auction[]>(keys.auctions)?.[0]).toMatchObject(expected);
  });

  it('ignores a status event that is not newer than the auction on screen', () => {
    const client = seeded();
    const before = client.getQueryData<Auction>(keys.auction('a1'));
    applyEvent(client, closedEvent({ version: 4 }));
    expect(client.getQueryData<Auction>(keys.auction('a1'))).toBe(before);
  });

  it('ends sold when the payment event arrives before the closing one', () => {
    const client = seeded();
    applyEvent(client, closedEvent({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED', version: 6 }));
    applyEvent(client, closedEvent({ version: 5 }));
    expect(client.getQueryData<Auction>(keys.auction('a1'))).toMatchObject({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED' });
  });
});

describe('an answer of the API that is behind the screen (GPW-227)', () => {
  const shown = auction({ currentPrice: 300, version: 6 });

  it('keeps the auction with the higher version, also when the event arrives during the read', async () => {
    const client = new QueryClient();
    client.setQueryData(keys.auction('a1'), auction({ version: 4 }));
    getAuction.mockImplementationOnce(async () => {
      client.setQueryData(keys.auction('a1'), shown);
      return auction({ version: 5 });
    });
    expect(await readAuction(client, 'a1')).toEqual(shown);
  });

  it('takes the answer when its version is the same or higher, and when nothing is on screen', async () => {
    const client = new QueryClient();
    for (const version of [6, 6, 7]) {
      const read = auction({ version, paymentStatus: 'SUCCEEDED' });
      getAuction.mockResolvedValueOnce(read);
      expect(await readAuction(client, 'a1')).toEqual(read);
      client.setQueryData(keys.auction('a1'), shown);
    }
  });

  it('compares each auction of the list, and follows the answer for which ones there are', async () => {
    const client = new QueryClient();
    client.setQueryData(keys.auctions, [shown, auction({ id: 'gone' })]);
    const [behind, added] = [auction({ version: 5 }), auction({ id: 'new', version: 0 })];
    listAuctions.mockResolvedValueOnce([behind, added]);
    expect(await readAuctions(client)).toEqual([shown, added]);
  });

  it('does not trust the list stored in a previous visit', async () => {
    const client = new QueryClient();
    client.setQueryData(keys.auctions, [shown], { updatedAt: 1 });
    const restored = auction({ version: 1 });
    listAuctions.mockResolvedValueOnce([restored]);
    expect(await readAuctions(client)).toEqual([restored]);
  });
});

describe('useClosingFallback', () => {
  function Watcher({ list, now }: { list: Auction[]; now: number }) {
    useClosingFallback(list, now, keys.auctions);
    return null;
  }

  async function render(client: QueryClient, list: Auction[], now: number, root = createRoot(document.createElement('div'))) {
    await act(async () => root.render(<QueryClientProvider client={client}><Watcher list={list} now={now} /></QueryClientProvider>));
    return root;
  }

  it('waits 5 seconds after closesAt before reloading', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const closesAt = NOW - CLOSING_FALLBACK_MS + 1;
    const root = await render(client, [auction({ closesAt: new Date(closesAt).toISOString() })], NOW);
    expect(CLOSING_FALLBACK_MS).toBe(5000);
    expect(invalidate).not.toHaveBeenCalled();
    await act(async () => root.unmount());
  });

  it('reloads once when an auction stays closing for 5 seconds, also on later ticks', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const late = [auction({ closesAt: new Date(NOW - CLOSING_FALLBACK_MS).toISOString() })];
    const root = await render(client, late, NOW);
    expect(invalidate).toHaveBeenCalledTimes(1);
    expect(invalidate).toHaveBeenCalledWith({ queryKey: keys.auctions });
    await render(client, late, NOW + 1000, root);
    await render(client, late, NOW + 2000, root);
    expect(invalidate).toHaveBeenCalledTimes(1);
    await act(async () => root.unmount());
  });

  it('tries again at 15 and 45 seconds while the server still says OPEN, then stops', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const closesAt = NOW - CLOSING_FALLBACK_MS;
    const late = [auction({ closesAt: new Date(closesAt).toISOString() })];
    const root = await render(client, late, NOW);
    await render(client, late, closesAt + 14_999, root);
    expect(invalidate).toHaveBeenCalledTimes(1);
    await render(client, late, closesAt + 15_000, root);
    expect(invalidate).toHaveBeenCalledTimes(2);
    await render(client, late, closesAt + 45_000, root);
    expect(invalidate).toHaveBeenCalledTimes(3);
    await render(client, late, closesAt + 600_000, root);
    expect(invalidate).toHaveBeenCalledTimes(3);
    await act(async () => root.unmount());
  });

  it('never reloads for an auction the server already closed', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const root = await render(client, [auction({ status: 'CLOSED', closesAt: new Date(NOW - 60_000).toISOString() })], NOW);
    expect(invalidate).not.toHaveBeenCalled();
    await act(async () => root.unmount());
  });
});
