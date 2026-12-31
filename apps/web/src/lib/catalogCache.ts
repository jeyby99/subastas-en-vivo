/**
 * The last catalogue, kept in localStorage so that it is on screen when the app opens without a
 * connection (GPW-231). Only the query ['auctions'] is stored, without the data of any person.
 */
import { createSyncStoragePersister } from '@tanstack/query-sync-storage-persister';
import type { PersistQueryClientOptions, PersistedClient } from '@tanstack/react-query-persist-client';
import type { Query } from '@tanstack/react-query';
import type { Auction } from '../api';
import { CATALOG_MAX_AGE_MS, keys } from './queries';

export const CATALOG_KEY = 'live-auctions.catalog';

const PERSONAL_FIELDS = ['sellerId', 'sellerName', 'leaderId', 'winner', 'winnerBidId'] as const;

function withoutPersonalData(auction: Auction): Partial<Auction> {
  const kept: Partial<Auction> = { ...auction };
  for (const field of PERSONAL_FIELDS) delete kept[field];
  // The demo keeps the photos as text inside the auction: too big to store twice.
  if (kept.imageUrl?.startsWith('data:')) kept.imageUrl = null;
  return kept;
}

/**
 * Exactly ['auctions']: a filter by prefix would also store the rooms and their bids. A list whose last
 * reload failed is still the last one known, so it counts too.
 */
const isCatalog = ({ queryKey, state }: Pick<Query, 'queryKey' | 'state'>): boolean =>
  queryKey.length === 1 && queryKey[0] === keys.auctions[0] && state.data !== undefined;

/** What is written. The age is the one of the data: opening the app again does not make an old list newer. */
export function serializeCatalog(client: PersistedClient): string {
  const [catalog] = client.clientState.queries;
  if (!catalog) return JSON.stringify({ ...client, timestamp: 0 });
  const { data, dataUpdatedAt } = catalog.state as { data: Auction[]; dataUpdatedAt: number };
  return JSON.stringify({
    buster: client.buster,
    timestamp: dataUpdatedAt,
    clientState: {
      mutations: [],
      queries: [
        {
          queryKey: catalog.queryKey,
          queryHash: catalog.queryHash,
          // Only the data: the state also has the last error, which is of no use in another visit.
          // The two counters are necessary: TanStack Query adds 1 to them, and without a number they become NaN,
          // which is never equal to itself, so a failed reload painted the list without end (blank page).
          state: {
            data: data.map(withoutPersonalData),
            dataUpdatedAt,
            status: 'success',
            dataUpdateCount: 0,
            errorUpdateCount: 0,
          },
        },
      ],
    },
  });
}

/** The browser may refuse localStorage (private mode, WebView): then there is no copy, and the app works. */
function browserStorage(): Storage | undefined {
  try {
    return window.localStorage;
  } catch {
    return undefined;
  }
}

export function catalogPersistence(
  version: string = import.meta.env.VITE_APP_VERSION || 'dev',
  /** At most one write in this time. */
  throttleTime = 1000,
): Omit<PersistQueryClientOptions, 'queryClient'> {
  return {
    persister: createSyncStoragePersister({
      storage: browserStorage(),
      key: CATALOG_KEY,
      serialize: serializeCatalog,
      throttleTime,
    }),
    maxAge: CATALOG_MAX_AGE_MS,
    // Another version of the app may expect other fields.
    buster: version,
    dehydrateOptions: { shouldDehydrateQuery: isCatalog, shouldDehydrateMutation: () => false },
    // Kept in memory as long as in storage: a query that is dropped takes the stored copy with it.
    hydrateOptions: { defaultOptions: { queries: { gcTime: CATALOG_MAX_AGE_MS } } },
  };
}
