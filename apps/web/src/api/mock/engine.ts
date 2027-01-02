// Business rules of the auction, written as pure functions over an in-memory state.
// They follow the rules agreed for apps/api (ADR-0002 in docs/architecture):
// one bid at a time per auction, minimum raise, server time decides closing, idempotent retries.

import type { NewCardAnswer } from '../client';
import type { ApiError, Auction, AuctionEvent, Bid, NewAuction, PendingPayment, User } from '../types';

export interface StoredUser extends User {
  passwordHash: string;
}

/** The time to pay after a declined charge (GPW-85), and the charge in progress. The public auction has neither. */
export interface PaymentWindow {
  deadline: string;
  charge?: { approved: boolean; answersAt: number };
}

export interface State {
  users: StoredUser[];
  auctions: Auction[];
  bids: Bid[];
  sequence: number;
  /** By auction id. Absent in the data that a browser saved before GPW-206. */
  payments?: Record<string, PaymentWindow>;
  /** Idempotency-Key of each publication with the data it carried (GPW-229); missing in older saved states. */
  publications?: { sellerId: string; key: string; auctionId: string; request: string }[];
}

export interface Result<T> {
  value: T;
  events: AuctionEvent[];
  /** True when an idempotent retry returned the already stored result. */
  replayed?: boolean;
}

export function fail(code: ApiError['code'], message: string, params?: Record<string, unknown>): never {
  const error: ApiError = { code, message, params };
  throw error;
}

export function nextId(state: State, prefix: string): string {
  state.sequence += 1;
  return `${prefix}-${state.sequence.toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
}

export function findAuction(state: State, id: string): Auction {
  return state.auctions.find((auction) => auction.id === id) ?? fail('NOT_FOUND', 'La subasta no existe.');
}

/** The amount the next bid must reach. The first bid may equal the starting price. */
export function minimumBid(
  auction: Pick<Auction, 'bidCount' | 'startingPrice' | 'currentPrice' | 'minimumRaise'>,
): number {
  if (auction.bidCount === 0) return auction.startingPrice;
  // Rounded to cents: 0.56 + 5 is 5.5600000000000005 in binary, more than the $5.56 the screen shows.
  return Math.round((auction.currentPrice + auction.minimumRaise) * 100) / 100;
}

/** At most two decimals. The tolerance is for binary fractions: 1.15 * 100 is 114.99999999999999. */
function isInCents(amount: number): boolean {
  return Math.abs(amount * 100 - Math.round(amount * 100)) < 1e-6;
}

/** The closing fields of an auction that has not closed yet. */
export const NO_RESULT = { outcome: 'PENDING', winner: null, finalPrice: null, paymentStatus: null } as const;

export function isOpen(auction: Auction, now: number): boolean {
  return auction.status === 'OPEN' && Date.parse(auction.closesAt) > now;
}

/**
 * Places a bid. The caller must hold the auction lock (the mock uses the Web Locks API,
 * the real server uses SELECT ... FOR UPDATE on the auction row).
 */
export function placeBid(
  state: State,
  input: { auctionId: string; bidder: User; amount: number; idempotencyKey: string; now: number },
): Result<Bid> {
  const { auctionId, bidder, amount, idempotencyKey, now } = input;
  if (!idempotencyKey.trim()) fail('VALIDATION_ERROR', 'Falta la clave de idempotencia.');
  if (!Number.isFinite(amount) || amount <= 0 || !isInCents(amount)) {
    fail('VALIDATION_ERROR', 'Ingresa un monto válido.');
  }

  // A retry of the same request returns the original bid instead of creating a second one.
  const previous = state.bids.find(
    (bid) => bid.auctionId === auctionId && bid.bidderId === bidder.id && bid.idempotencyKey === idempotencyKey,
  );
  if (previous) {
    if (previous.amount !== amount) fail('IDEMPOTENCY_KEY_REUSED', 'Esta clave de idempotencia ya se usó con otro monto.');
    return { value: previous, events: [], replayed: true };
  }

  const [owed] = pendingPayments(state, bidder.id);
  if (owed) fail('PAYMENT_PENDING', 'Tienes un pago pendiente.', { auctionId: owed.auctionId });

  const auction = findAuction(state, auctionId);
  if (!isOpen(auction, now)) fail('AUCTION_CLOSED', 'La subasta ya cerró.');
  if (auction.sellerId === bidder.id) fail('SELLER_CANNOT_BID', 'No puedes pujar en tu propia subasta.');
  const minimum = minimumBid(auction);
  if (amount < minimum) fail('BID_TOO_LOW', `La puja mínima es $${minimum}.`, { minimum });
  if (!bidder.cardVerified) fail('CARD_REQUIRED', 'Para pujar, primero registra tu tarjeta.');

  for (const bid of state.bids) {
    if (bid.auctionId === auctionId && bid.status === 'ACCEPTED') bid.status = 'OUTBID';
  }
  const bid: Bid = {
    id: nextId(state, 'bid'),
    auctionId,
    bidderId: bidder.id,
    bidderName: bidder.displayName,
    amount,
    status: 'ACCEPTED',
    idempotencyKey,
    createdAt: new Date(now).toISOString(),
  };
  state.bids.push(bid);
  auction.currentPrice = amount;
  auction.bidCount += 1;
  auction.leaderId = bidder.id;
  auction.version += 1;

  return {
    value: bid,
    events: [
      { type: 'bid', auctionId, bid, version: auction.version },
      {
        type: 'price',
        auctionId,
        currentPrice: auction.currentPrice,
        bidCount: auction.bidCount,
        leaderId: auction.leaderId,
        version: auction.version,
      },
    ],
  };
}

/** Closes every auction whose closing time has passed and records the winning bid. */
export function closeDueAuctions(state: State, now: number): Result<string[]> {
  const closed: string[] = [];
  const events: AuctionEvent[] = [];
  for (const auction of state.auctions) {
    if (auction.status !== 'OPEN' || Date.parse(auction.closesAt) > now) continue;
    const winner = state.bids.find((bid) => bid.auctionId === auction.id && bid.status === 'ACCEPTED') ?? null;
    for (const bid of state.bids) {
      if (bid.auctionId !== auction.id) continue;
      if (bid === winner) bid.status = 'WON';
      else if (bid.status === 'ACCEPTED' || bid.status === 'OUTBID') bid.status = 'LOST';
    }
    auction.status = 'CLOSED';
    auction.winnerBidId = winner?.id ?? null;
    // GPW-130: with a winner the outcome stays PENDING until the payment (GPW-133); without bids, no sale.
    auction.outcome = winner ? 'PENDING' : 'CLOSED_WITHOUT_SALE';
    auction.winner = winner ? { id: winner.bidderId, displayName: winner.bidderName } : null;
    auction.finalPrice = winner?.amount ?? null;
    auction.paymentStatus = winner ? 'PENDING' : null;
    auction.version += 1;
    closed.push(auction.id);
    events.push(statusEvent(auction));
  }
  return { value: closed, events };
}

function awaitingPayment(state: State, auctionId: string): Auction {
  const auction = findAuction(state, auctionId);
  if (auction.status !== 'CLOSED' || !auction.winner || auction.outcome !== 'PENDING') {
    fail('VALIDATION_ERROR', 'Solo se puede pagar una subasta cerrada con ganador y pago pendiente.');
  }
  return auction;
}

export const PAYMENT_WINDOW_MS = 24 * 60 * 60_000;
const CHARGE_MS = 1_500;

/** What GET /api/auth/me tells the winner (GPW-85): every purchase with a declined charge, the nearest deadline first. */
export function pendingPayments(state: State, userId: string): PendingPayment[] {
  return Object.entries(state.payments ?? {})
    .map(([auctionId, { deadline }]) => ({ auction: findAuction(state, auctionId), deadline }))
    .filter(({ auction }) => auction.winner?.id === userId)
    .map(({ auction, deadline }) => ({
      auctionId: auction.id,
      title: auction.title,
      amount: auction.finalPrice ?? auction.currentPrice,
      deadline,
      paymentStatus: auction.paymentStatus === 'FAILED' ? ('FAILED' as const) : ('PENDING' as const),
    }))
    .sort((a, b) => Date.parse(a.deadline) - Date.parse(b.deadline));
}

/** The charge was declined. Only the first time starts the 24 hours. */
export function declinePayment(state: State, auctionId: string, now: number): Result<Auction> {
  const auction = awaitingPayment(state, auctionId);
  const payments = (state.payments ??= {});
  payments[auctionId] = { deadline: payments[auctionId]?.deadline ?? new Date(now + PAYMENT_WINDOW_MS).toISOString() };
  auction.paymentStatus = 'FAILED';
  auction.version += 1;
  return { value: auction, events: [statusEvent(auction)] };
}

/** A new card charges every declined purchase that still has time. The answers arrive with `settlePayments`. */
export function chargeNewCard(state: State, userId: string, answer: NewCardAnswer, now: number): Result<string[]> {
  const due = pendingPayments(state, userId).filter((owed) => owed.paymentStatus === 'FAILED' && Date.parse(owed.deadline) > now);
  const events = due.map(({ auctionId }, index) => {
    const auction = findAuction(state, auctionId);
    const approved = answer === 'paid' || (answer === 'first-paid' && index === 0);
    state.payments![auctionId]!.charge = { approved, answersAt: now + CHARGE_MS };
    auction.paymentStatus = 'PENDING';
    auction.version += 1;
    return statusEvent(auction);
  });
  return { value: due.map((owed) => owed.auctionId), events };
}

/** Ends the charges in progress, and closes without a sale what nobody paid in time. */
export function settlePayments(state: State, now: number): Result<string[]> {
  const events: AuctionEvent[] = [];
  for (const [auctionId, { charge }] of Object.entries(state.payments ?? {})) {
    if (!charge || charge.answersAt > now) continue;
    events.push(...(charge.approved ? simulatePayment(state, auctionId) : declinePayment(state, auctionId, now)).events);
  }
  for (const [auctionId, { charge, deadline }] of Object.entries(state.payments ?? {})) {
    if (charge || Date.parse(deadline) > now) continue;
    const auction = findAuction(state, auctionId);
    auction.outcome = 'CLOSED_WITHOUT_SALE';
    auction.version += 1;
    delete state.payments![auctionId];
    events.push(statusEvent(auction));
  }
  return { value: events.map((event) => event.auctionId), events };
}

/** Prototype only: plays the Stripe webhook of GPW-133 telling that the winner's payment succeeded. */
export function simulatePayment(state: State, auctionId: string): Result<Auction> {
  const auction = awaitingPayment(state, auctionId);
  delete state.payments?.[auctionId];
  auction.outcome = 'SOLD';
  auction.paymentStatus = 'SUCCEEDED';
  auction.version += 1;
  return { value: auction, events: [statusEvent(auction)] };
}

function statusEvent(auction: Auction): AuctionEvent {
  return {
    type: 'status',
    auctionId: auction.id,
    status: auction.status,
    winnerBidId: auction.winnerBidId,
    outcome: auction.outcome,
    winner: auction.winner,
    finalPrice: auction.finalPrice,
    paymentStatus: auction.paymentStatus ?? null,
    version: auction.version,
  };
}

export function createAuction(
  state: State,
  seller: User,
  input: NewAuction,
  now: number,
  idempotencyKey?: string,
): Result<Auction> {
  // As the API: the key is checked first, so a retry after the closing time still gets the first auction.
  const request = JSON.stringify(input);
  const first = idempotencyKey
    ? state.publications?.find((item) => item.sellerId === seller.id && item.key === idempotencyKey)
    : undefined;
  if (first) {
    if (first.request !== request) fail('IDEMPOTENCY_KEY_REUSED', 'Esta clave de idempotencia ya se usó con otros datos.');
    return { value: findAuction(state, first.auctionId), events: [], replayed: true };
  }
  const title = input.title.trim();
  if (title.length < 3) fail('VALIDATION_ERROR', 'El título debe tener al menos 3 caracteres.');
  if (!Number.isFinite(input.startingPrice) || input.startingPrice < 1) {
    fail('VALIDATION_ERROR', 'El precio inicial debe ser de al menos $1.');
  }
  const closesAt = Date.parse(input.closesAt);
  if (!Number.isFinite(closesAt) || closesAt <= now + 60_000) {
    fail('VALIDATION_ERROR', 'El cierre debe ser al menos un minuto en el futuro.');
  }
  const auction: Auction = {
    id: nextId(state, 'auc'),
    sellerId: seller.id,
    sellerName: seller.displayName,
    sellerCity: seller.city,
    title,
    description: input.description.trim(),
    category: input.category,
    imageUrl: input.imageUrl ?? null,
    startingPrice: input.startingPrice,
    currentPrice: input.startingPrice,
    minimumRaise: 5,
    bidCount: 0,
    watchers: 0,
    status: 'OPEN',
    closesAt: new Date(closesAt).toISOString(),
    leaderId: null,
    winnerBidId: null,
    ...NO_RESULT,
    version: 1,
    createdAt: new Date(now).toISOString(),
  };
  state.auctions.push(auction);
  if (idempotencyKey) {
    (state.publications ??= []).push({ sellerId: seller.id, key: idempotencyKey, auctionId: auction.id, request });
  }
  return { value: auction, events: [{ type: 'created', auctionId: auction.id, version: auction.version }] };
}

/** A bid made by one of the sample users, so the presenter can show the "outbid" state live. */
export function rivalBid(state: State, auctionId: string, now: number): Result<Bid> {
  const auction = findAuction(state, auctionId);
  const rival =
    state.users.find(
      (user) => user.id.startsWith('rival') && user.id !== auction.leaderId && user.id !== auction.sellerId,
    ) ?? fail('VALIDATION_ERROR', 'No hay otro postor disponible.');
  return placeBid(state, {
    auctionId,
    bidder: rival,
    amount: minimumBid(auction),
    idempotencyKey: `rival-${now}`,
    now,
  });
}
