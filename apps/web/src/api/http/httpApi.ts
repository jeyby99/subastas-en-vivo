import type { AuctionApi } from '../client';
import type { Auction, NewAuction } from '../types';
import type { HttpClient } from './httpClient';

/** The Catalog part of AuctionApi over REST (GPW-100). Sign-in is GPW-99; bids and STOMP are GPW-101. */
export type CatalogApi = Pick<AuctionApi, 'listAuctions' | 'getAuction' | 'createAuction'>;

/** Photo upload comes in a later sprint, so only an image that is already a web address is sent. */
function publicImageUrl(imageUrl: string | null | undefined): string | null {
  return imageUrl && /^https?:\/\//i.test(imageUrl) ? imageUrl : null;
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
