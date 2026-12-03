// Data transfer objects shared by the web app and the API.
// They mirror the REST contract that apps/api will expose in Sprint 2 (see docs/architecture).

export type Role = 'BUYER' | 'SELLER' | 'ADMIN';
export type AuctionStatus = 'SCHEDULED' | 'OPEN' | 'CLOSED';
export type BidStatus = 'ACCEPTED' | 'OUTBID' | 'WON' | 'LOST';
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
  | 'TOO_MANY_ATTEMPTS';

export interface User {
  id: string;
  email: string;
  displayName: string;
  city: string;
  roles: Role[];
  cardVerified: boolean;
}

export interface Auction {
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

export interface NewAuction {
  title: string;
  description: string;
  category: Category;
  startingPrice: number;
  closesAt: string;
  /** Prototype: a downscaled data URL. Sprint 2+: the URL returned by the upload endpoint. */
  imageUrl?: string | null;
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
  | { type: 'status'; auctionId: string; status: AuctionStatus; winnerBidId: string | null; version: number }
  | { type: 'created'; auctionId: string; version: number };

export function isApiError(value: unknown): value is ApiError {
  return typeof value === 'object' && value !== null && 'code' in value && 'message' in value;
}
