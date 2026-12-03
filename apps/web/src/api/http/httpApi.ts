import type { AuctionApi } from '../client';
import type { Auction, NewAuction } from '../types';
import type { HttpClient } from './httpClient';

/** The Catalog part of AuctionApi over REST (GPW-100). Sign-in is GPW-99; bids and STOMP are GPW-101. */
export type CatalogApi = Pick<AuctionApi, 'listAuctions' | 'getAuction' | 'createAuction'>;

/** Photo upload comes in a later sprint, so only an image that is already a web address is sent. */
function publicImageUrl(imageUrl: string | null | undefined): string | null {
  return imageUrl && /^https?:\/\//i.test(imageUrl) ? imageUrl : null;
}

/** Calls whose REST or STOMP side belongs to another task fail until that task connects them. */
function notConnectedYet(task: string): () => Promise<never> {
  return () => Promise.reject(new Error(`Not connected to the API yet (${task}).`));
}

/**
 * The full AuctionApi in `http` mode. Only the Catalog calls go to the API for now; mixing the
 * other calls with the mock would mix two sets of data (spec GPW-100, open question 2).
 */
export function createHttpApi(http: HttpClient): AuctionApi {
  return {
    ...createHttpCatalogApi(http),
    register: notConnectedYet('GPW-99'),
    login: notConnectedYet('GPW-99'),
    me: notConnectedYet('GPW-99'),
    bidHistory: notConnectedYet('GPW-101'),
    placeBid: notConnectedYet('GPW-101'),
    // Realtime updates come with GPW-101; until then nothing is pushed.
    subscribe: () => () => undefined,
    // Prototype-only controls: the real server closes auctions on its own schedule.
    simulateRivalBid: notConnectedYet('prototype only'),
    closeNow: notConnectedYet('prototype only'),
    closeDueAuctions: () => Promise.resolve(),
    resetDemo: notConnectedYet('prototype only'),
  };
}

export function createHttpCatalogApi(http: HttpClient): CatalogApi {
  return {
    listAuctions: () => http.get<Auction[]>('/api/auctions'),

    getAuction: (id) => http.get<Auction>(`/api/auctions/${encodeURIComponent(id)}`),

    createAuction: (token, input: NewAuction) =>
      http.post<Auction>('/api/auctions', {
        token,
        body: { ...input, imageUrl: publicImageUrl(input.imageUrl) },
      }),
  };
}
