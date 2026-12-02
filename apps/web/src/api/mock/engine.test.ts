import { beforeEach, describe, expect, it } from 'vitest';
import type { ApiError, User } from '../types';
import * as engine from './engine';
import { createSeed } from './seed';

const NOW = Date.parse('2026-11-26T15:00:00Z');
let state: engine.State;
let buyer: User;

function error(run: () => unknown): ApiError {
  try {
    run();
  } catch (caught) {
    return caught as ApiError;
  }
  throw new Error('Expected the call to fail');
}

beforeEach(async () => {
  state = await createSeed(NOW);
  buyer = state.users.find((user) => user.id === 'user-demo-buyer')!;
});

describe('placeBid', () => {
  it('accepts a bid at the minimum raise and makes the bidder the leader', () => {
    const { value, events } = engine.placeBid(state, {
      auctionId: 'auc-1',
      bidder: buyer,
      amount: 105,
      idempotencyKey: 'k1',
      now: NOW,
    });
    const auction = engine.findAuction(state, 'auc-1');
    expect(value.status).toBe('ACCEPTED');
    expect(auction.currentPrice).toBe(105);
    expect(auction.leaderId).toBe(buyer.id);
    expect(events.map((event) => event.type)).toEqual(['bid', 'price']);
    expect(state.bids.filter((bid) => bid.auctionId === 'auc-1' && bid.status === 'ACCEPTED')).toHaveLength(1);
  });

  it('rejects a bid below the current price plus the minimum raise', () => {
    const failure = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 104, idempotencyKey: 'k1', now: NOW }),
    );
    expect(failure.code).toBe('BID_TOO_LOW');
    expect(failure.params).toEqual({ minimum: 105 });
  });

  it('lets the first bid match the starting price', () => {
    const { value } = engine.placeBid(state, {
      auctionId: 'auc-2',
      bidder: buyer,
      amount: 80,
      idempotencyKey: 'k1',
      now: NOW,
    });
    expect(value.amount).toBe(80);
  });

  it('returns the stored bid when the same request is retried', () => {
    const first = engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    const retry = engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    expect(retry.replayed).toBe(true);
    expect(retry.value.id).toBe(first.value.id);
    expect(engine.findAuction(state, 'auc-1').bidCount).toBe(4);
  });

  it('scopes idempotency keys to each bidder', () => {
    engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'same', now: NOW });
    const rival = state.users.find((user) => user.id === 'rival-lucia')!;
    const second = engine.placeBid(state, { auctionId: 'auc-1', bidder: rival, amount: 110, idempotencyKey: 'same', now: NOW });
    expect(second.replayed).toBeUndefined();
    expect(second.value.bidderId).toBe('rival-lucia');
  });

  it('serializes two bids for the same amount: the second one is too low', () => {
    const rival = state.users.find((user) => user.id === 'rival-lucia')!;
    engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'a', now: NOW });
    const failure = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: rival, amount: 105, idempotencyKey: 'b', now: NOW }),
    );
    expect(failure.code).toBe('BID_TOO_LOW');
  });

  it('does not let sellers bid on their own auction', () => {
    const seller = state.users.find((user) => user.id === 'seller-ana')!;
    const failure = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: seller, amount: 105, idempotencyKey: 'k1', now: NOW }),
    );
    expect(failure.code).toBe('SELLER_CANNOT_BID');
  });

  it('rejects bids after the closing time, even before the scheduler runs', () => {
    const failure = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW + 6 * 60_000 }),
    );
    expect(failure.code).toBe('AUCTION_CLOSED');
  });
});

describe('closeDueAuctions', () => {
  it('closes due auctions and records the highest bid as the winner', () => {
    const { value: bid } = engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    const { value: closed, events } = engine.closeDueAuctions(state, NOW + 6 * 60_000);
    const auction = engine.findAuction(state, 'auc-1');
    expect(closed).toEqual(['auc-1']);
    expect(auction.status).toBe('CLOSED');
    expect(auction.winnerBidId).toBe(bid.id);
    expect(state.bids.find((stored) => stored.id === bid.id)?.status).toBe('WON');
    expect(events).toHaveLength(1);
  });

  it('does nothing twice', () => {
    engine.closeDueAuctions(state, NOW + 6 * 60_000);
    expect(engine.closeDueAuctions(state, NOW + 7 * 60_000).value).toEqual([]);
  });
});

describe('createAuction', () => {
  it('opens a new auction at its starting price', () => {
    const { value } = engine.createAuction(
      state,
      buyer,
      {
        title: 'Guitarra acústica',
        description: 'Con funda',
        category: 'MUSIC',
        startingPrice: 80,
        closesAt: new Date(NOW + 2 * 60 * 60_000).toISOString(),
      },
      NOW,
    );
    expect(value.status).toBe('OPEN');
    expect(value.currentPrice).toBe(80);
    expect(engine.minimumBid(value)).toBe(80);
  });

  it('rejects a closing time in the past', () => {
    const failure = error(() =>
      engine.createAuction(
        state,
        buyer,
        { title: 'Lámpara', description: '', category: 'HOME', startingPrice: 10, closesAt: new Date(NOW).toISOString() },
        NOW,
      ),
    );
    expect(failure.code).toBe('VALIDATION_ERROR');
  });
});
