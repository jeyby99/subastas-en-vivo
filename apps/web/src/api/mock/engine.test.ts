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

  it.each([128.02, 128.05, 2065.93, 2621.43])('accepts %d, a valid amount with cents', (amount) => {
    const { value } = engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount, idempotencyKey: 'k1', now: NOW });
    expect(value.amount).toBe(amount);
  });

  it.each([105.001, 105.999])('rejects %d, which has more than two decimals', (amount) => {
    const failure = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount, idempotencyKey: 'k1', now: NOW }),
    );
    expect(failure.code).toBe('VALIDATION_ERROR');
  });

  it('adds the minimum raise in exact cents', () => {
    const auction = { bidCount: 1, startingPrice: 1, currentPrice: 1.06, minimumRaise: 5 };
    expect(engine.minimumBid(auction)).toBe(6.06);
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

  it('rejects the same key with another amount (GPW-229)', () => {
    engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    const reused = error(() =>
      engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 110, idempotencyKey: 'k1', now: NOW }),
    );
    expect(reused.code).toBe('IDEMPOTENCY_KEY_REUSED');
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

  it('records the winner, final price and a pending payment, and sends them in the status event', () => {
    engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    const { events } = engine.closeDueAuctions(state, NOW + 6 * 60_000);
    const closing = { outcome: 'PENDING', winner: { id: buyer.id, displayName: buyer.displayName }, finalPrice: 105, paymentStatus: 'PENDING' };
    expect(engine.findAuction(state, 'auc-1')).toMatchObject(closing);
    expect(events[0]).toMatchObject({ type: 'status', status: 'CLOSED', ...closing });
  });

  it('closes an auction with no bids without a sale', () => {
    engine.findAuction(state, 'auc-2').closesAt = new Date(NOW - 1000).toISOString();
    const { events } = engine.closeDueAuctions(state, NOW);
    const closing = { outcome: 'CLOSED_WITHOUT_SALE', winner: null, finalPrice: null, paymentStatus: null };
    expect(engine.findAuction(state, 'auc-2')).toMatchObject({ status: 'CLOSED', winnerBidId: null, ...closing });
    expect(events.find((event) => event.auctionId === 'auc-2')).toMatchObject(closing);
  });
});

describe('simulatePayment', () => {
  it('marks a closed auction with a winner as sold and paid, with a new version and one status event', () => {
    engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'k1', now: NOW });
    engine.closeDueAuctions(state, NOW + 6 * 60_000);
    const version = engine.findAuction(state, 'auc-1').version;
    const { value, events } = engine.simulatePayment(state, 'auc-1');
    expect(value).toMatchObject({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED', version: version + 1 });
    expect(events).toEqual([expect.objectContaining({ type: 'status', outcome: 'SOLD', paymentStatus: 'SUCCEEDED', version: version + 1 })]);
  });

  it('refuses an auction that is still open', () => {
    expect(error(() => engine.simulatePayment(state, 'auc-1')).code).toBe('VALIDATION_ERROR');
  });

  it('refuses an auction that closed without a sale', () => {
    engine.findAuction(state, 'auc-2').closesAt = new Date(NOW - 1000).toISOString();
    engine.closeDueAuctions(state, NOW);
    expect(error(() => engine.simulatePayment(state, 'auc-2')).code).toBe('VALIDATION_ERROR');
  });
});

describe('declined payment (GPW-206)', () => {
  const LATER = NOW + 6 * 60_000;
  const owed = () => engine.pendingPayments(state, buyer.id);

  /** The buyer wins the auction and the charge is declined at `at`. */
  function winAndDecline(id: string, amount: number, at: number) {
    engine.placeBid(state, { auctionId: id, bidder: buyer, amount, idempotencyKey: id, now: NOW });
    engine.findAuction(state, id).closesAt = new Date(NOW + 1000).toISOString();
    engine.closeDueAuctions(state, LATER);
    return () => engine.declinePayment(state, id, at);
  }

  it('gives 24 hours to pay, only in the user of the winner', () => {
    const { value, events } = winAndDecline('auc-1', 105, LATER)();
    const deadline = new Date(LATER + engine.PAYMENT_WINDOW_MS).toISOString();
    expect(owed()).toEqual([{ auctionId: 'auc-1', title: 'Cámara de rollo vintage', amount: 105, deadline, paymentStatus: 'FAILED' }]);
    expect(engine.pendingPayments(state, 'rival-carlos')).toEqual([]);
    expect(value).toMatchObject({ outcome: 'PENDING', paymentStatus: 'FAILED' });
    expect(JSON.stringify([value, events])).not.toContain(deadline);
  });

  it('blocks every bid of the winner until the payment is resolved, but answers a repeated bid', () => {
    winAndDecline('auc-1', 105, LATER)();
    const bid = () => engine.placeBid(state, { auctionId: 'auc-4', bidder: buyer, amount: 155, idempotencyKey: 'new', now: LATER });
    expect(error(bid)).toMatchObject({ code: 'PAYMENT_PENDING', params: { auctionId: 'auc-1' } });
    expect(engine.placeBid(state, { auctionId: 'auc-1', bidder: buyer, amount: 105, idempotencyKey: 'auc-1', now: LATER }).replayed).toBe(true);

    engine.chargeNewCard(state, buyer.id, 'paid', LATER);
    expect(error(bid).code).toBe('PAYMENT_PENDING');
    engine.settlePayments(state, LATER + 2_000);
    expect(bid().value.status).toBe('ACCEPTED');
  });

  it('charges every declined purchase with a new card, the nearest deadline first, each with its result', () => {
    const first = winAndDecline('auc-1', 105, LATER);
    winAndDecline('auc-3', 245, LATER + 1000)();
    first();
    expect(owed().map((purchase) => purchase.auctionId)).toEqual(['auc-1', 'auc-3']);
    const [, before] = owed();

    engine.chargeNewCard(state, buyer.id, 'first-paid', LATER + 2000);
    expect(owed().map((purchase) => purchase.paymentStatus)).toEqual(['PENDING', 'PENDING']);
    engine.settlePayments(state, LATER + 10_000);
    expect(engine.findAuction(state, 'auc-1')).toMatchObject({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED' });
    expect(owed()).toEqual([before]); // the same deadline as the first time
  });

  it('closes without a sale when the time ends, and a later card charges nothing', () => {
    winAndDecline('auc-1', 105, LATER)();
    const end = LATER + engine.PAYMENT_WINDOW_MS;
    expect(engine.chargeNewCard(state, buyer.id, 'paid', end).value).toEqual([]);
    expect(engine.settlePayments(state, end - 1).events).toEqual([]);
    expect(engine.settlePayments(state, end).events).toEqual([
      expect.objectContaining({ type: 'status', outcome: 'CLOSED_WITHOUT_SALE', paymentStatus: 'FAILED' }),
    ]);
    expect(owed()).toEqual([]);
  });

  it('waits for a charge that started in time', () => {
    winAndDecline('auc-1', 105, LATER)();
    const end = LATER + engine.PAYMENT_WINDOW_MS;
    engine.chargeNewCard(state, buyer.id, 'paid', end - 1000);
    expect(engine.settlePayments(state, end).events).toEqual([]);
    engine.settlePayments(state, end + 1000);
    expect(engine.findAuction(state, 'auc-1').outcome).toBe('SOLD');
  });
});

describe('seed and new auctions', () => {
  it('start with no result', () => {
    const empty = { outcome: 'PENDING', winner: null, finalPrice: null, paymentStatus: null };
    expect(engine.findAuction(state, 'auc-1')).toMatchObject(empty);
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

  it('returns the first auction for a repeat with the same key, even after the closing time (GPW-229)', () => {
    const input = {
      title: 'Guitarra acústica',
      description: 'Con funda',
      category: 'MUSIC' as const,
      startingPrice: 80,
      closesAt: new Date(NOW + 2 * 60_000).toISOString(),
    };
    const first = engine.createAuction(state, buyer, input, NOW, 'key-1');
    const repeat = engine.createAuction(state, buyer, input, NOW + 10 * 60_000, 'key-1');

    expect(repeat.replayed).toBe(true);
    expect(repeat.value.id).toBe(first.value.id);
    expect(repeat.events).toEqual([]);
    const reused = error(() => engine.createAuction(state, buyer, { ...input, title: 'Otra guitarra' }, NOW, 'key-1'));
    expect(reused.code).toBe('IDEMPOTENCY_KEY_REUSED');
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
