// Data transfer objects shared by the web app and the API.
// They mirror the REST contract that apps/api will expose in Sprint 2 (see docs/architecture).

export type Role = 'BUYER' | 'SELLER' | 'ADMIN';
export type AuctionStatus = 'SCHEDULED' | 'OPEN' | 'CLOSED';
export type BidStatus = 'ACCEPTED' | 'OUTBID' | 'WON' | 'LOST';
/** `PENDING` while open and, with a winner, until the payment succeeds (GPW-130, GPW-133). */
export type AuctionOutcome = 'PENDING' | 'SOLD' | 'CLOSED_WITHOUT_SALE';
/** Status of the winner's latest payment attempt (GPW-133). */
export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED';
export type Category = 'CAMERAS' | 'MUSIC' | 'BIKES' | 'HOME';

export type ErrorCode =
  | 'VALIDATION_ERROR'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'AUCTION_CLOSED'
  | 'SELLER_CANNOT_BID'
  | 'BID_TOO_LOW'
  | 'EMAIL_TAKEN'
  | 'INVALID_CREDENTIALS'
  | 'TOO_MANY_ATTEMPTS'
  | 'PAYMENTS_UNAVAILABLE'
  | 'ASSISTANT_UNAVAILABLE'
  | 'SUGGESTION_UNAVAILABLE'
  | 'PAYMENT_PENDING'
  | 'TOO_MANY_REQUESTS'
  | 'IDEMPOTENCY_KEY_REUSED';

/** A purchase whose charge was declined, until it is paid or its time ends (GPW-85, GPW-206). */
export interface PendingPayment {
  auctionId: string;
  title: string;
  amount: number;
  /** End of the 24 hours to pay. Only the API decides it. */
  deadline: string;
  /** `FAILED`: a new card pays it. `PENDING`: its new charge is in progress. */
  paymentStatus: 'FAILED' | 'PENDING';
}

export interface User {
  id: string;
  email: string;
  displayName: string;
  city: string;
  roles: Role[];
  cardVerified: boolean;
  /** The nearest deadline first. While it has one, the user cannot bid. Absent until the API has GPW-85. */
  pendingPayments?: PendingPayment[];
}

/** Public data of the winning bidder. Never carries the e-mail. */
export interface Winner {
  id: string;
  displayName: string;
}

/** What the server decided when the auction closed. */
export interface AuctionClosing {
  outcome: AuctionOutcome;
  /** Set only when the auction is CLOSED with a winner. */
  winner: Winner | null;
  /** Amount of the winning bid. Set only when the auction is CLOSED with a winner. */
  finalPrice: number | null;
  /** Absent until the API charges winners (GPW-133). */
  paymentStatus?: PaymentStatus | null;
}

export interface Auction extends AuctionClosing {
  id: string;
  sellerId: string;
  sellerName: string;
  sellerCity: string;
  title: string;
  description: string;
  category: Category;
  /** Main photo of the item, or null when the seller did not upload one. */
  imageUrl: string | null;
  startingPrice: number;
  currentPrice: number;
  minimumRaise: number;
  bidCount: number;
  watchers: number;
  status: AuctionStatus;
  closesAt: string;
  leaderId: string | null;
  winnerBidId: string | null;
  /** Increases on every committed change; realtime clients ignore events older than what they show. */
  version: number;
  createdAt: string;
}

export interface Bid {
  id: string;
  auctionId: string;
  bidderId: string;
  bidderName: string;
  amount: number;
  status: BidStatus;
  idempotencyKey: string;
  createdAt: string;
}

export interface ApiError {
  code: ErrorCode;
  message: string;
  params?: Record<string, unknown>;
}

export interface Session {
  token: string;
  user: User;
}

/** What Stripe.js needs to save a card (GPW-237). `clientSecret` is never stored or logged. */
export interface CardRegistration {
  clientSecret: string;
  publishableKey: string;
}

export interface NewAuction {
  title: string;
  description: string;
  category: Category;
  startingPrice: number;
  closesAt: string;
  /** Prototype: a downscaled data URL. Sprint 2+: the URL returned by the upload endpoint. */
  imageUrl?: string | null;
}

/** A first text for an item, written by an AI from its photo (GPW-152). Plain text, never HTML. */
export interface ItemSuggestion {
  title: string;
  description: string;
}

export interface Registration {
  displayName: string;
  email: string;
  password: string;
  city: string;
}

/** Realtime events. The server publishes them only after the transaction commits. */
export type AuctionEvent =
  | { type: 'price'; auctionId: string; currentPrice: number; bidCount: number; leaderId: string | null; version: number }
  | { type: 'bid'; auctionId: string; bid: Bid; version: number }
  | ({ type: 'status'; auctionId: string; status: AuctionStatus; winnerBidId: string | null; version: number } & AuctionClosing)
  | { type: 'created'; auctionId: string; version: number };

export function isApiError(value: unknown): value is ApiError {
  return typeof value === 'object' && value !== null && 'code' in value && 'message' in value;
}
