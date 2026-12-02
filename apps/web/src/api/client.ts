import type { Auction, AuctionEvent, Bid, NewAuction, Registration, Session, User } from './types';

/**
 * Everything the UI needs from the backend. The UI depends only on this interface:
 * Sprint 1 plugs in the in-browser mock, Sprint 2 plugs in REST + STOMP against Spring Boot.
 */
export interface AuctionApi {
  register(input: Registration): Promise<Session>;
  login(email: string, password: string): Promise<Session>;
  me(token: string): Promise<User>;

  listAuctions(): Promise<Auction[]>;
  getAuction(id: string): Promise<Auction>;
  bidHistory(id: string): Promise<Bid[]>;
  createAuction(token: string, input: NewAuction): Promise<Auction>;
  placeBid(token: string, auctionId: string, amount: number, idempotencyKey: string): Promise<Bid>;

  /** Equivalent of a STOMP subscription to /topic/auctions/{id}/... Returns an unsubscribe function. */
  subscribe(listener: (event: AuctionEvent) => void): () => void;

  /** Prototype only: lets the presenter show what happens when someone else bids. */
  simulateRivalBid(auctionId: string): Promise<Bid>;
  /** Prototype only: moves an auction's closing time to now and closes it. */
  closeNow(auctionId: string): Promise<void>;
  /** Prototype only: closes due auctions (the real server runs this on a schedule). */
  closeDueAuctions(): Promise<void>;
  /** Prototype only: restores the sample data. */
  resetDemo(): Promise<void>;
}
