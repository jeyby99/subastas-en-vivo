import { describe, expect, it } from 'vitest';
import type { Auction } from '../api';
import { auctionResult } from './result';

const NOW = Date.parse('2026-12-09T15:00:00Z');
const PAST = new Date(NOW - 60_000).toISOString();

function make(overrides: Partial<Auction> = {}): Auction {
  return {
    id: 'auc-1',
    sellerId: 'seller',
    sellerName: 'Seller',
    sellerCity: 'Quito',
    title: 'Bike',
    description: '',
    category: 'BIKES',
    imageUrl: null,
    startingPrice: 180,
    currentPrice: 240,
    minimumRaise: 5,
    bidCount: 3,
    watchers: 0,
    status: 'OPEN',
    closesAt: new Date(NOW + 60 * 60_000).toISOString(),
    leaderId: 'ana',
    winnerBidId: null,
    outcome: 'PENDING',
    winner: null,
    finalPrice: null,
    paymentStatus: null,
    version: 4,
    createdAt: PAST,
    ...overrides,
  };
}

const closedWithWinner = (overrides: Partial<Auction> = {}) =>
  make({
    status: 'CLOSED',
    closesAt: PAST,
    currentPrice: 260,
    winnerBidId: 'bid-9',
    winner: { id: 'ana', displayName: 'Ana' },
    finalPrice: 260,
    paymentStatus: 'PENDING',
    ...overrides,
  });

describe('auctionResult', () => {
  it('shows a live auction with no result', () => {
    const result = auctionResult(make(), NOW, 'buyer');
    expect(result).toMatchObject({ kind: 'live', badge: 'En vivo', panel: null, card: null, account: null });
  });

  it('shows an auction closing in less than ten minutes as ending soon', () => {
    const result = auctionResult(make({ closesAt: new Date(NOW + 60_000).toISOString() }), NOW, 'buyer');
    expect(result).toMatchObject({ kind: 'ending', badge: 'Termina pronto' });
  });

  it('shows Closing, and no winner or price, when the clock passed closesAt but the server still says OPEN', () => {
    const result = auctionResult(make({ closesAt: PAST }), NOW, 'ana');
    expect(result).toMatchObject({
      kind: 'closing',
      badge: 'Cerrando…',
      panel: 'Cerrando la subasta…',
      card: 'Cerrando…',
      account: 'Cerrando…',
    });
    expect(JSON.stringify(result)).not.toContain('$');
    expect(JSON.stringify(result)).not.toContain('Ana');
  });

  it('tells everyone else who won and the final price', () => {
    const result = auctionResult(closedWithWinner(), NOW, 'buyer');
    expect(result).toMatchObject({
      kind: 'closed',
      tone: 'closed',
      badge: 'Cerrada',
      panel: 'Ganó Ana con $260',
      card: 'Precio final $260 · Ganó Ana',
      account: 'Perdida',
    });
  });

  it('tells the winner the payment is pending', () => {
    const result = auctionResult(closedWithWinner(), NOW, 'ana');
    expect(result).toMatchObject({ tone: 'won', panel: '¡Ganaste! Pago pendiente de $260', account: 'Ganada' });
  });

  it('tells the seller who won their auction', () => {
    const result = auctionResult(closedWithWinner(), NOW, 'seller');
    expect(result.panel).toBe('Tu subasta cerró: ganó Ana con $260');
  });

  it('shows a signed-out visitor the same as any other user', () => {
    expect(auctionResult(closedWithWinner(), NOW, null)).toEqual(auctionResult(closedWithWinner(), NOW, 'buyer'));
  });

  it('tells only the winner that the payment failed', () => {
    const failed = closedWithWinner({ paymentStatus: 'FAILED' });
    expect(auctionResult(failed, NOW, 'ana')).toMatchObject({
      tone: 'failed',
      badge: 'Cerrada',
      panel: 'No pudimos cobrar $260. Revisa tu tarjeta.',
    });
    expect(auctionResult(failed, NOW, 'buyer')).toEqual(auctionResult(closedWithWinner(), NOW, 'buyer'));
  });

  it('shows an auction closed without bids as without sale', () => {
    const unsold = make({ status: 'CLOSED', closesAt: PAST, bidCount: 0, leaderId: null, outcome: 'CLOSED_WITHOUT_SALE' });
    expect(auctionResult(unsold, NOW, 'seller')).toMatchObject({
      kind: 'unsold',
      tone: 'unsold',
      badge: 'Sin venta',
      panel: 'Cerró sin pujas: no hubo venta.',
      card: 'Sin venta',
      account: 'Sin venta',
    });
  });

  it('shows a paid auction as sold, from the outcome', () => {
    const sold = closedWithWinner({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED' });
    expect(auctionResult(sold, NOW, 'buyer')).toMatchObject({
      kind: 'sold',
      tone: 'sold',
      badge: 'Vendida',
      panel: 'Vendida a Ana por $260',
      card: 'Vendida · $260 · Ana',
      account: 'Perdida',
    });
    expect(auctionResult(sold, NOW, 'ana')).toMatchObject({ panel: 'Pago confirmado. ¡Es tuyo!', account: 'Vendida' });
  });

  it('shows a paid auction as sold from the payment status even if the outcome is not updated yet', () => {
    const paid = closedWithWinner({ outcome: 'PENDING', paymentStatus: 'SUCCEEDED' });
    expect(auctionResult(paid, NOW, 'buyer').kind).toBe('sold');
  });

  it('falls back to the current price when the API sends no outcome (before GPW-130)', () => {
    const legacy = make({ status: 'CLOSED', closesAt: PAST }) as Partial<Auction>;
    delete legacy.outcome;
    delete legacy.winner;
    delete legacy.finalPrice;
    const result = auctionResult(legacy as Auction, NOW, 'buyer');
    expect(result).toMatchObject({ kind: 'closed', badge: 'Cerrada', panel: 'Subasta cerrada. Precio final: $240.' });
    expect(result.card).toBe('Precio final $240');
  });

  it('uses the current price when a winner comes without a final price', () => {
    const result = auctionResult(closedWithWinner({ finalPrice: null, currentPrice: 255 }), NOW, 'buyer');
    expect(result.panel).toBe('Ganó Ana con $255');
  });

  describe('without a sale after a declined payment (GPW-206)', () => {
    const unpaid = closedWithWinner({ outcome: 'CLOSED_WITHOUT_SALE', paymentStatus: 'FAILED' });

    it.each(['buyer', 'seller', null])('does not say who did not pay to %s', (userId) => {
      const result = auctionResult(unpaid, NOW, userId);
      expect(result).toMatchObject({ kind: 'unsold', badge: 'Sin venta', panel: 'Cerró sin venta: el pago no se completó.' });
      expect(JSON.stringify(result)).not.toContain('Ana');
    });

    it('tells the winner that the time ended', () => {
      expect(auctionResult(unpaid, NOW, 'ana').panel).toBe('Se acabó el tiempo para pagar. La subasta cerró sin venta y no se cobró nada.');
    });

    it('keeps the text of an auction without bids', () => {
      const result = auctionResult(closedWithWinner({ outcome: 'CLOSED_WITHOUT_SALE', winner: null, paymentStatus: null }), NOW, 'ana');
      expect(result.panel).toBe('Cerró sin pujas: no hubo venta.');
    });

    it('says in the account that the payment is pending', () => {
      expect(auctionResult(closedWithWinner({ paymentStatus: 'FAILED' }), NOW, 'ana').account).toBe('Pago pendiente');
    });
  });
});
