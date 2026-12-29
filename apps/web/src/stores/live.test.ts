import { beforeEach, describe, expect, it } from 'vitest';
import { useLiveStore } from './live';

const store = () => useLiveStore.getState();
const price = (version: number) =>
  ({ type: 'price', auctionId: 'a1', currentPrice: 100, bidCount: 1, leaderId: 'u1', version }) as const;

describe('live store (GPW-231)', () => {
  beforeEach(() => useLiveStore.setState(useLiveStore.getInitialState(), true));

  it('keeps the last event of each auction, without its price, and ignores an older one', () => {
    store().recordEvent(price(5));
    store().recordEvent(price(4));
    store().recordEvent({ ...price(2), auctionId: 'a2' });

    expect(store().lastEvent).toEqual({ a1: { type: 'price', version: 5 }, a2: { type: 'price', version: 2 } });
  });

  it('forgets a pending bid only when the answer is about that attempt', () => {
    store().startBid('a1', { key: 'k2', bidderId: 'u1', amount: 120 });
    store().startBid('a2', { key: 'k9', bidderId: 'u1', amount: 50 });

    store().endBid('a1', 'k1');
    expect(store().pendingBid.a1?.amount).toBe(120);

    store().endBid('a1', 'k2');
    expect(store().pendingBid).toEqual({ a2: { key: 'k9', bidderId: 'u1', amount: 50 } });
  });

  it('writes nothing in localStorage', () => {
    store().startBid('a1', { key: 'k1', bidderId: 'u1', amount: 120 });
    expect(localStorage.length).toBe(0);
  });
});
