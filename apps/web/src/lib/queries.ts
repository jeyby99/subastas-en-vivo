// Server state with TanStack Query (studied in GPW-13), kept fresh by realtime events.
import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { api, isDemo, type Auction, type AuctionEvent, type Bid } from '../api';

export const keys = {
  auctions: ['auctions'] as const,
  auction: (id: string) => ['auctions', id] as const,
  bids: (id: string) => ['auctions', id, 'bids'] as const,
  /** The signed-in user of a token (GET /api/auth/me), GPW-135. */
  me: (token: string) => ['me', token] as const,
};

export const useAuctions = () => useQuery({ queryKey: keys.auctions, queryFn: () => api.listAuctions() });

export const useAuction = (id: string) =>
  useQuery({ queryKey: keys.auction(id), queryFn: () => api.getAuction(id), retry: false });

export const useBidHistory = (id: string) =>
  useQuery({ queryKey: keys.bids(id), queryFn: () => api.bidHistory(id) });

/** Applies an event only if it is newer than what the cache shows (the auction version). */
function patchAuction(auction: Auction | undefined, event: AuctionEvent): Auction | undefined {
  if (!auction || auction.id !== event.auctionId || event.version <= auction.version) return auction;
  switch (event.type) {
    case 'price':
      return {
        ...auction,
        currentPrice: event.currentPrice,
        bidCount: event.bidCount,
        leaderId: event.leaderId,
        version: event.version,
      };
    case 'status':
      return { ...auction, status: event.status, winnerBidId: event.winnerBidId, version: event.version };
    default:
      return auction;
  }
}

export function applyEvent(client: QueryClient, event: AuctionEvent) {
  if (event.type === 'created') {
    void client.invalidateQueries({ queryKey: keys.auctions });
    return;
  }
  client.setQueryData<Auction>(keys.auction(event.auctionId), (current) => patchAuction(current, event));
  client.setQueryData<Auction[]>(keys.auctions, (list) => list?.map((item) => patchAuction(item, event) ?? item));
  if (event.type === 'bid') {
    client.setQueryData<Bid[]>(keys.bids(event.auctionId), (history) =>
      history && !history.some((bid) => bid.id === event.bid.id)
        ? [event.bid, ...history.map((bid) => (bid.status === 'ACCEPTED' ? { ...bid, status: 'OUTBID' as const } : bid))]
        : history,
    );
  }
  if (event.type === 'status') void client.invalidateQueries({ queryKey: keys.bids(event.auctionId) });
}

/**
 * One realtime subscription for the whole app, plus the closing check.
 * With the real backend the scheduler runs on the server; the mock asks every open tab to run it.
 */
export function useRealtime() {
  const client = useQueryClient();
  useEffect(() => {
    const unsubscribe = api.subscribe((event) => applyEvent(client, event));
    const closing = isDemo ? window.setInterval(() => void api.closeDueAuctions(), 1000) : undefined;
    return () => {
      unsubscribe();
      window.clearInterval(closing);
    };
  }, [client]);
}

/**
 * Receives the realtime events of one auction while its room is open. When the subscription starts on a
 * new connection, the auction and its bids are reloaded, since events sent while it was down are lost.
 */
export function useWatchAuction(id: string) {
  const client = useQueryClient();
  useEffect(() => {
    if (!id) return undefined;
    // keys.auction(id) is a prefix of keys.bids(id), so both are reloaded.
    return api.watchAuction(id, () => void client.invalidateQueries({ queryKey: keys.auction(id) }));
  }, [client, id]);
}

/** Current time, refreshed every second, for countdowns. */
export function useNow(intervalMs = 1000): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs);
    return () => window.clearInterval(timer);
  }, [intervalMs]);
  return now;
}
