// The result of an auction as every screen shows it (GPW-134, "Screen states" of the spec).
// Only the server decides the result: the browser clock can only stop new bids ("closing").
import type { Auction } from '../api';
import { displayStatus, formatPrice } from './format';

export type ResultKind = 'live' | 'ending' | 'closing' | 'closed' | 'unsold' | 'sold';

/** Style of the badge and the bid panel message. */
export type ResultTone = 'live' | 'ending' | 'closing' | 'closed' | 'won' | 'unsold' | 'sold' | 'failed';

export interface AuctionResult {
  kind: ResultKind;
  tone: ResultTone;
  badge: string;
  /** Message of the bid panel in the room; null while the auction accepts bids. */
  panel: string | null;
  /** Line under the price on the auction card; null while the auction accepts bids. */
  card: string | null;
  /** Status in "Mi cuenta"; null while the auction accepts bids. */
  account: string | null;
}

const open = (kind: 'live' | 'ending', badge: string): AuctionResult => ({
  kind,
  tone: kind,
  badge,
  panel: null,
  card: null,
  account: null,
});

/**
 * Turns the server data of an auction into what the screens show to `userId` (null when signed out).
 * Tolerates an API without the closing fields (before GPW-130) by showing a plain "closed" with the
 * current price.
 */
export function auctionResult(auction: Auction, now: number, userId: string | null): AuctionResult {
  const status = displayStatus(auction, now);
  if (status === 'live') return open('live', 'En vivo');
  if (status === 'ending') return open('ending', 'Termina pronto');
  if (status === 'closing') {
    return {
      kind: 'closing',
      tone: 'closing',
      badge: 'Cerrando…',
      panel: 'Cerrando la subasta…',
      card: 'Cerrando…',
      account: 'Cerrando…',
    };
  }

  if (auction.outcome === 'CLOSED_WITHOUT_SALE') {
    // With a payment, somebody won and did not pay in time. The text never says who (GPW-206).
    let panel = 'Cerró sin pujas: no hubo venta.';
    if (auction.paymentStatus === 'FAILED') {
      panel =
        userId !== null && userId === auction.winner?.id
          ? 'Se acabó el tiempo para pagar. La subasta cerró sin venta y no se cobró nada.'
          : 'Cerró sin venta: el pago no se completó.';
    }
    return {
      kind: 'unsold',
      tone: 'unsold',
      badge: 'Sin venta',
      panel,
      card: 'Sin venta',
      account: 'Sin venta',
    };
  }

  const winner = auction.winner ?? null;
  if (!winner) {
    const price = formatPrice(auction.currentPrice);
    return {
      kind: 'closed',
      tone: 'closed',
      badge: 'Cerrada',
      panel: `Subasta cerrada. Precio final: ${price}.`,
      card: `Precio final ${price}`,
      account: 'Cerrada',
    };
  }

  const price = formatPrice(auction.finalPrice ?? auction.currentPrice);
  const isWinner = userId !== null && userId === winner.id;
  const isSeller = userId !== null && userId === auction.sellerId;

  if (auction.outcome === 'SOLD' || auction.paymentStatus === 'SUCCEEDED') {
    return {
      kind: 'sold',
      tone: 'sold',
      badge: 'Vendida',
      panel: isWinner ? 'Pago confirmado. ¡Es tuyo!' : `Vendida a ${winner.displayName} por ${price}`,
      card: `Vendida · ${price} · ${winner.displayName}`,
      account: isWinner ? 'Vendida' : 'Perdida',
    };
  }

  let tone: ResultTone = 'closed';
  let panel = `Ganó ${winner.displayName} con ${price}`;
  if (isWinner && auction.paymentStatus === 'FAILED') {
    tone = 'failed';
    panel = `No pudimos cobrar ${price}. Revisa tu tarjeta.`;
  } else if (isWinner) {
    tone = 'won';
    panel = `¡Ganaste! Pago pendiente de ${price}`;
  } else if (isSeller) {
    panel = `Tu subasta cerró: ganó ${winner.displayName} con ${price}`;
  }
  return {
    kind: 'closed',
    tone,
    badge: 'Cerrada',
    panel,
    card: `Precio final ${price} · Ganó ${winner.displayName}`,
    account: isWinner ? (tone === 'failed' ? 'Pago pendiente' : 'Ganada') : 'Perdida',
  };
}
