/**
 * The live session (GPW-231, docs/specs/GPW-231-tanstack-zustand-live-state.md): what this browser knows
 * about its connection, the last event that arrived over STOMP and the bid it is sending.
 *
 * In memory only. Prices, bids and results are never here: they belong to TanStack Query, and a second
 * copy could disagree with the first.
 */
import { create } from 'zustand';
import type { AuctionEvent } from '../api';

/** A bid sent and not answered yet. It is not an accepted bid and does not change the current price. */
export interface PendingBid {
  /** Idempotency-Key of the attempt. The real bid carries the same one. */
  key: string;
  bidderId: string;
  amount: number;
}

export interface LastEvent {
  type: AuctionEvent['type'];
  version: number;
}

interface LiveState {
  /** False after the realtime connection drops. True while it is still being opened: that is not a drop. */
  realtimeUp: boolean;
  /** By auction id. */
  lastEvent: Record<string, LastEvent>;
  /** By auction id. */
  pendingBid: Record<string, PendingBid>;
  setRealtimeUp(up: boolean): void;
  recordEvent(event: AuctionEvent): void;
  startBid(auctionId: string, bid: PendingBid): void;
  /** Forgets the pending bid of that attempt. A late answer about an older attempt changes nothing. */
  endBid(auctionId: string, key: string): void;
}

export const useLiveStore = create<LiveState>()((set) => ({
  realtimeUp: true,
  lastEvent: {},
  pendingBid: {},
  setRealtimeUp: (realtimeUp) => set({ realtimeUp }),
  recordEvent: ({ auctionId, type, version }) =>
    set((state) =>
      version < (state.lastEvent[auctionId]?.version ?? 0)
        ? state
        : { lastEvent: { ...state.lastEvent, [auctionId]: { type, version } } },
    ),
  startBid: (auctionId, bid) => set((state) => ({ pendingBid: { ...state.pendingBid, [auctionId]: bid } })),
  endBid: (auctionId, key) =>
    set((state) => {
      if (state.pendingBid[auctionId]?.key !== key) return state;
      const { [auctionId]: _ended, ...pendingBid } = state.pendingBid;
      return { pendingBid };
    }),
}));
