// Server state with TanStack Query (studied in GPW-13), kept fresh by realtime events.
import { hashKey, useQuery, useQueryClient, type QueryClient, type QueryKey } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { api, isDemo, type Auction, type AuctionEvent, type Bid, type User } from '../api';
import { useLiveStore } from '../stores/live';
import { displayStatus } from './format';

export const keys = {
  auctions: ['auctions'] as const,
  auction: (id: string) => ['auctions', id] as const,
  bids: (id: string) => ['auctions', id, 'bids'] as const,
  bidOn: (userId: string) => ['auctions-bid-on', userId] as const,
  /** The signed-in user of a token (GET /api/auth/me), GPW-135. */
  me: (token: string) => ['me', token] as const,
};

/** How long the last catalogue is kept, in memory and in localStorage (lib/catalogCache.ts, GPW-231). */
export const CATALOG_MAX_AGE_MS = 24 * 60 * 60_000;

const startedAt = Date.now();

/** True while the list on screen comes from a previous visit and the API has not answered in this one. */
export const isStoredCopy = (list: { data?: unknown; dataUpdatedAt: number }): boolean =>
  list.data !== undefined && list.dataUpdatedAt < startedAt;

/**
 * The API can answer from a read database that is a moment behind (GPW-227), so an older version never
 * replaces the auction on screen, as with the events.
 */
const newest = (shown: Auction | undefined, read: Auction): Auction =>
  shown && shown.version > read.version ? shown : read;

export async function readAuction(client: QueryClient, id: string): Promise<Auction> {
  const read = await api.getAuction(id);
  return newest(client.getQueryData<Auction>(keys.auction(id)), read);
}

export async function readAuctions(client: QueryClient): Promise<Auction[]> {
  const read = await api.listAuctions();
  const list = client.getQueryState<Auction[]>(keys.auctions);
  // The copy of a previous visit never wins: the database may have been restored since then.
  if (!list?.data || isStoredCopy(list)) return read;
  const shown = new Map(list.data.map((auction) => [auction.id, auction]));
  return read.map((auction) => newest(shown.get(auction.id), auction));
}

export const useAuctions = () =>
  useQuery({
    queryKey: keys.auctions,
    queryFn: ({ client }) => readAuctions(client),
    gcTime: CATALOG_MAX_AGE_MS,
    // A copy of a previous visit is always asked again, even one stored a second ago.
    staleTime: ({ state }) => (isStoredCopy(state) ? 0 : 5_000),
  });

export const useAuction = (id: string) =>
  useQuery({ queryKey: keys.auction(id), queryFn: ({ client }) => readAuction(client, id), retry: false });

export const useBidHistory = (id: string) =>
  useQuery({ queryKey: keys.bids(id), queryFn: () => api.bidHistory(id) });

/** The ids of the auctions where this person placed a bid, for "Mi cuenta" (GPW-156). */
export const useAuctionsBidOn = (userId: string | undefined) =>
  useQuery({
    queryKey: keys.bidOn(userId ?? ''),
    queryFn: () => api.auctionsBidOn(userId!),
    enabled: userId !== undefined,
    staleTime: 0, // always asked again: the person may come from placing a bid
  });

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

/**
 * Adds a bid to the history, newest first. Two events can arrive in the wrong order, but each accepted
 * bid is higher than the one before, so the amount gives its place: a late, lower bid was already outbid.
 */
export function addBid(history: Bid[] | undefined, added: Bid): Bid[] | undefined {
  if (!history || history.some((bid) => bid.id === added.id)) return history;
  const outbid = (bid: Bid): Bid => (bid.status === 'ACCEPTED' ? { ...bid, status: 'OUTBID' } : bid);
  const position = history.findIndex((bid) => bid.amount < added.amount);
  const place = position === -1 ? history.length : position;
  return [
    ...history.slice(0, place),
    place === 0 ? added : outbid(added),
    ...history.slice(place).map(outbid),
  ];
}

export function applyEvent(client: QueryClient, event: AuctionEvent) {
  useLiveStore.getState().recordEvent(event);
  if (event.type === 'created') {
    void client.invalidateQueries({ queryKey: keys.auctions });
    return;
  }
  client.setQueryData<Auction>(keys.auction(event.auctionId), (current) => patchAuction(current, event));
  // One auction changed, not the whole list: it keeps its age, so a stored copy is still taken as old (GPW-231).
  client.setQueryData<Auction[]>(keys.auctions, (list) => list?.map((item) => patchAuction(item, event) ?? item), {
    updatedAt: client.getQueryState(keys.auctions)?.dataUpdatedAt,
  });
  if (event.type === 'bid') {
    client.setQueryData<Bid[]>(keys.bids(event.auctionId), (history) => addBid(history, event.bid));
  }
  if (event.type !== 'status') return;
  void client.invalidateQueries({ queryKey: keys.bids(event.auctionId) });
  // What the winner owes is only in their user (GPW-206): the event never says it.
  for (const [queryKey, user] of client.getQueriesData<User>({ queryKey: ['me'] })) {
    if (user && user.id === event.winner?.id) void client.invalidateQueries({ queryKey });
  }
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
