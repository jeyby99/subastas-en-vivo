// Server state with TanStack Query (studied in GPW-13), kept fresh by realtime events.
import { hashKey, useQuery, useQueryClient, type QueryClient, type QueryKey } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { api, isDemo, type Auction, type AuctionEvent, type Bid } from '../api';
import { displayStatus } from './format';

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
      return {
        ...auction,
        status: event.status,
        winnerBidId: event.winnerBidId,
        outcome: event.outcome,
        winner: event.winner,
        finalPrice: event.finalPrice,
        paymentStatus: event.paymentStatus ?? null,
        version: event.version,
      };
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

/** How long an auction may stay "closing" before the screen asks the server again (GPW-134). */
export const CLOSING_FALLBACK_MS = 5000;
/** When to ask again, counted from `closesAt`, while the server still answers OPEN; then it stops. */
export const CLOSING_RETRIES_MS = [CLOSING_FALLBACK_MS, 15_000, 45_000] as const;

/**
 * The server closes an auction within 2 s of `closesAt` and publishes a `status` event. If that event does
 * not arrive (the connection dropped, or the screen does not watch the auction, like the list and
 * "Mi cuenta"), this reloads `queryKey` at each step of CLOSING_RETRIES_MS while an auction is still
 * "closing", so the screen ends up showing what the server decided. It never reloads more than that.
 */
export function useClosingFallback(auctions: Auction[] | undefined, now: number, queryKey: QueryKey) {
  const client = useQueryClient();
  /** Reloads already made per auction id. */
  const reloads = useRef(new Map<string, number>());
  const key = hashKey(queryKey);
  useEffect(() => {
    let due = false;
    for (const auction of auctions ?? []) {
      if (displayStatus(auction, now) !== 'closing') continue;
      const done = reloads.current.get(auction.id) ?? 0;
      const next = CLOSING_RETRIES_MS[done];
      if (next === undefined || now - Date.parse(auction.closesAt) < next) continue;
      reloads.current.set(auction.id, done + 1);
      due = true;
    }
    if (due) void client.invalidateQueries({ queryKey: JSON.parse(key) as QueryKey });
  }, [auctions, now, client, key]);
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
