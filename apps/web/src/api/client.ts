import type { Auction, AuctionEvent, Bid, CardRegistration, ItemSuggestion, NewAuction, Registration, Session, User } from './types';

/** `first-paid`: with several purchases, only the one with the nearest deadline is paid. */
export type NewCardAnswer = 'paid' | 'declined' | 'first-paid';

/**
 * Everything the UI needs from the backend. The UI depends only on this interface:
 * Sprint 1 plugs in the in-browser mock, Sprint 2 plugs in REST + STOMP against Spring Boot.
 */
export interface AuctionApi {
  register(input: Registration): Promise<Session>;
  login(email: string, password: string): Promise<Session>;
  me(token: string): Promise<User>;
  /** Starts saving a card. Its number goes from Stripe's fields to Stripe, never through this interface (GPW-66). */
  startCardRegistration(token: string): Promise<CardRegistration>;

  listAuctions(): Promise<Auction[]>;
  getAuction(id: string): Promise<Auction>;
  bidHistory(id: string): Promise<Bid[]>;
  /** The ids of the auctions where this person placed a bid (GPW-156). */
  auctionsBidOn(userId: string): Promise<string[]>;
  /** The same `idempotencyKey` with the same data returns the first auction instead of a second one (GPW-229). */
  createAuction(token: string, input: NewAuction, idempotencyKey?: string): Promise<Auction>;
  /** Asks for a first title and description. The photo, a JPEG, goes to the AI provider; nothing is saved (GPW-152). */
  suggestText(token: string, photo: Blob): Promise<ItemSuggestion>;
  placeBid(token: string, auctionId: string, amount: number, idempotencyKey: string): Promise<Bid>;

  /** Receives the realtime events (STOMP /topic/auctions/{id}/...). Returns an unsubscribe function. */
  subscribe(listener: (event: AuctionEvent) => void): () => void;
  /**
   * Receives the events of one auction while the returned function is not called. `onResync` runs when
   * the subscription starts on a new connection, so the caller reloads what it may have missed.
   */
  watchAuction(auctionId: string, onResync: () => void): () => void;
  /** Tells `listener` when the realtime connection drops (false) and comes back (true), GPW-78. */
  watchConnection(listener: (up: boolean) => void): () => void;

  /** Prototype only: lets the presenter show what happens when someone else bids. */
  simulateRivalBid(auctionId: string): Promise<Bid>;
  /** Prototype only: moves an auction's closing time to now and closes it. */
  closeNow(auctionId: string): Promise<void>;
  /** Prototype only: plays the payment provider confirming the winner's payment (GPW-133 webhook). */
  simulatePayment(auctionId: string): Promise<void>;
  /** Prototype only: plays the payment provider declining the charge (GPW-85). */
  simulateDeclinedPayment(auctionId: string): Promise<void>;
  /** Prototype only: moves the end of the time to pay to now. */
  endPaymentWindow(auctionId: string): Promise<void>;
  /** Prototype only: plays Stripe confirming a new card, and what it answers to the new charges. */
  simulateNewCard(token: string, answer: NewCardAnswer): Promise<void>;
  /** Prototype only: closes due auctions (the real server runs this on a schedule). */
  closeDueAuctions(): Promise<void>;
  /** Prototype only: restores the sample data. */
  resetDemo(): Promise<void>;
}
