import type { AuctionApi } from '../client';
import type { Auction, Bid, CardRegistration, ItemSuggestion, NewAuction, Session, User } from '../types';
import { graphql } from './graphql';
import type { HttpClient } from './httpClient';
import type { Realtime } from './realtime';

/** The Catalog part of AuctionApi over REST (GPW-100). */
export type CatalogApi = Pick<AuctionApi, 'listAuctions' | 'getAuction' | 'createAuction' | 'suggestText'>;

/** The Accounts part of AuctionApi over REST (GPW-99). */
export type AccountsApi = Pick<AuctionApi, 'register' | 'login' | 'me' | 'startCardRegistration'>;

/** The Bidding part of AuctionApi: REST for bids, STOMP for what other people do (GPW-101). */
export type BiddingApi = Pick<
  AuctionApi,
  'bidHistory' | 'auctionsBidOn' | 'placeBid' | 'subscribe' | 'watchAuction' | 'watchConnection'
>;

/** One bid is enough to know that the person was there. With REST it was one request for each auction (GPW-156). */
const AUCTIONS_WITH_A_BID_OF = `query AuctionsWithABidOf($userId: ID!) {
  auctions { id bids(bidderId: $userId, first: 1) { id } }
}`;

/** Photo upload comes in a later sprint, so only an image that is already a web address is sent. */
function publicImageUrl(imageUrl: string | null | undefined): string | null {
  return imageUrl && /^https?:\/\//i.test(imageUrl) ? imageUrl : null;
}

function prototypeOnly(): Promise<never> {
  return Promise.reject(new Error('Not available with the API (prototype only).'));
}

const auctionPath = (id: string) => `/api/auctions/${encodeURIComponent(id)}`;

/** The full AuctionApi in `http` mode. The prototype-only controls fail: the server runs the auctions. */
export function createHttpApi(http: HttpClient, realtime: Realtime): AuctionApi {
  return {
    ...createHttpCatalogApi(http),
    ...createHttpAccountsApi(http),
    ...createHttpBiddingApi(http, realtime),
    simulateRivalBid: prototypeOnly,
    closeNow: prototypeOnly,
    simulatePayment: prototypeOnly,
    simulateDeclinedPayment: prototypeOnly,
    endPaymentWindow: prototypeOnly,
    simulateNewCard: prototypeOnly,
    // The real server closes auctions on its own schedule.
    closeDueAuctions: () => Promise.resolve(),
    resetDemo: prototypeOnly,
  };
}

export function createHttpCatalogApi(http: HttpClient): CatalogApi {
  return {
    listAuctions: () => http.get<Auction[]>('/api/auctions'),

    getAuction: (id) => http.get<Auction>(auctionPath(id)),

    createAuction: (token, input: NewAuction, idempotencyKey) =>
      http.post<Auction>('/api/auctions', {
        token,
        body: { ...input, imageUrl: publicImageUrl(input.imageUrl) },
        headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
      }),

    suggestText: (token, photo) => http.post<ItemSuggestion>('/api/auctions/suggestion', { token, body: photo }),
  };
}

export function createHttpAccountsApi(http: HttpClient): AccountsApi {
  return {
    register: (input) => http.post<Session>('/api/auth/register', { body: input }),

    login: (email, password) => http.post<Session>('/api/auth/login', { body: { email, password } }),

    me: (token) => http.get<User>('/api/auth/me', { token }),

    startCardRegistration: (token) => http.post<CardRegistration>('/api/payments/card-registrations', { token }),
  };
}

export function createHttpBiddingApi(http: HttpClient, realtime: Realtime): BiddingApi {
  return {
    bidHistory: (id) => http.get<Bid[]>(`${auctionPath(id)}/bids`),

    auctionsBidOn: async (userId) => {
      const { auctions } = await graphql<{ auctions: { id: string; bids: { id: string }[] }[] }>(
        http,
        AUCTIONS_WITH_A_BID_OF,
        { userId },
      );
      return auctions.filter((auction) => auction.bids.length > 0).map((auction) => auction.id);
    },

    // The same key on a retry lets the server answer 200 with the first bid instead of a second one.
    placeBid: (token, auctionId, amount, idempotencyKey) =>
      http.post<Bid>(`${auctionPath(auctionId)}/bids`, {
        token,
        body: { amount },
        headers: { 'Idempotency-Key': idempotencyKey },
      }),

    subscribe: (listener) => realtime.subscribe(listener),

    watchAuction: (auctionId, onResync) => realtime.watchAuction(auctionId, onResync),

    watchConnection: (listener) => realtime.watchConnection(listener),
  };
}
