import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { Auction, Bid } from '../api';
import { useSessionStore } from '../stores/session';
import { useUiStore } from '../stores/ui';
import { applyEvent, keys } from './queries';

vi.mock('../api', async (original) => ({ ...(await original<typeof import('../api')>()), api: {} }));

/**
 * GPW-135, criterion 7: STOMP events patch the TanStack Query caches in place. The screens get the new
 * price and bid without another GET, and no server data is copied into the Zustand stores.
 */
const auction = { id: 'a1', currentPrice: 100, bidCount: 1, leaderId: 'u1', status: 'OPEN', version: 1 } as Auction;
const firstBid = { id: 'b1', auctionId: 'a1', bidderId: 'u1', amount: 100, status: 'ACCEPTED' } as Bid;
const newBid = { id: 'b2', auctionId: 'a1', bidderId: 'u2', amount: 120, status: 'ACCEPTED' } as Bid;

const cleanups: Array<() => void> = [];
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()));

/** Mounts a query the way a screen does (same staleTime as App.tsx) and waits for its first load. */
async function watched<T>(client: QueryClient, queryKey: readonly unknown[], data: T) {
  const fetch = vi.fn().mockResolvedValue(data);
  const observer = new QueryObserver(client, { queryKey, queryFn: fetch, staleTime: 5_000 });
  cleanups.push(observer.subscribe(() => undefined));
  await vi.waitFor(() => expect(client.getQueryData(queryKey)).toBeDefined());
  return fetch;
}

describe('STOMP events and the query caches (GPW-135)', () => {
  it('updates the room and the list from a price event without fetching again', async () => {
    const client = new QueryClient();
    const fetchAuction = await watched(client, keys.auction('a1'), auction);
    const fetchList = await watched(client, keys.auctions, [auction]);

    applyEvent(client, { type: 'price', auctionId: 'a1', currentPrice: 120, bidCount: 2, leaderId: 'u2', version: 2 });
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(client.getQueryData<Auction>(keys.auction('a1'))?.currentPrice).toBe(120);
    expect(client.getQueryData<Auction[]>(keys.auctions)?.[0].currentPrice).toBe(120);
    expect(fetchAuction).toHaveBeenCalledOnce();
    expect(fetchList).toHaveBeenCalledOnce();
  });

  it('adds a new bid to the history without fetching it again', async () => {
    const client = new QueryClient();
    const fetchBids = await watched(client, keys.bids('a1'), [firstBid]);

    applyEvent(client, { type: 'bid', auctionId: 'a1', bid: newBid, version: 2 });
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(client.getQueryData<Bid[]>(keys.bids('a1'))?.map((bid) => [bid.id, bid.status])).toEqual([
      ['b2', 'ACCEPTED'],
      ['b1', 'OUTBID'],
    ]);
    expect(fetchBids).toHaveBeenCalledOnce();
  });

  it('keeps the highest bid on top when an older bid arrives late', async () => {
    const client = new QueryClient();
    const highest = { ...newBid, id: 'b3', bidderId: 'u3', amount: 130 };
    await watched(client, keys.bids('a1'), [firstBid]);

    applyEvent(client, { type: 'bid', auctionId: 'a1', bid: highest, version: 3 });
    applyEvent(client, { type: 'bid', auctionId: 'a1', bid: newBid, version: 2 });

    expect(client.getQueryData<Bid[]>(keys.bids('a1'))?.map((bid) => [bid.id, bid.status])).toEqual([
      ['b3', 'ACCEPTED'],
      ['b2', 'OUTBID'],
      ['b1', 'OUTBID'],
    ]);
  });

  it('keeps server data out of the Zustand stores', () => {
    const fields = (state: object) =>
      Object.entries(state).filter(([, value]) => typeof value !== 'function').map(([key]) => key);

    expect(fields(useSessionStore.getState())).toEqual(['token', 'expired']);
    expect(fields(useUiStore.getState())).toEqual(['theme']);
  });
});
