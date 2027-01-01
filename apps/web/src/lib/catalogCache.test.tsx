import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient } from '@tanstack/react-query';
import { PersistQueryClientProvider, persistQueryClientRestore, persistQueryClientSave } from '@tanstack/react-query-persist-client';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction } from '../api';
import { Account } from '../pages/Account';
import { AuctionList } from '../pages/AuctionList';
import { useSessionStore } from '../stores/session';
import { CATALOG_KEY, catalogPersistence } from './catalogCache';
import { applyEvent, CATALOG_MAX_AGE_MS, keys } from './queries';

const { listAuctions, auctionsBidOn, me } = vi.hoisted(() => ({ listAuctions: vi.fn(), auctionsBidOn: vi.fn(), me: vi.fn() }));
vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, listAuctions, auctionsBidOn, me } };
});

const HOUR = 60 * 60_000;
const auction: Auction = {
  id: 'auc-1', sellerId: 'seller-secret', sellerName: 'Rosa Secret', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 200,
  minimumRaise: 5, bidCount: 1, watchers: 0, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z', leaderId: 'buyer',
  winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, version: 2, createdAt: '2026-01-01T00:00:00.000Z',
};
const sold: Auction = {
  ...auction, id: 'auc-2', title: 'Sold camera', status: 'CLOSED', closesAt: '2026-01-01T00:00:00.000Z', outcome: 'SOLD',
  winner: { id: 'winner-secret', displayName: 'Luis Secret' }, winnerBidId: 'bid-secret', finalPrice: 200,
};

const save = (client: QueryClient, version = '1.0.0') =>
  persistQueryClientSave({ queryClient: client, ...catalogPersistence(version, 0) });
const stored = () => localStorage.getItem(CATALOG_KEY);

/** The copy that a previous visit left, `age` ago. */
async function previousVisit(age: number, version = '1.0.0') {
  const client = new QueryClient();
  client.setQueryData(keys.auctions, [auction, sold], { updatedAt: Date.now() - age });
  await save(client, version);
  await vi.waitFor(() => expect(stored()).not.toBeNull());
  client.clear();
}

async function restored(version = '1.0.0') {
  const client = new QueryClient();
  await persistQueryClientRestore({ queryClient: client, ...catalogPersistence(version, 0) });
  return client.getQueryData<Auction[]>(keys.auctions);
}

afterEach(() => localStorage.clear());

describe('stored catalogue (GPW-231)', () => {
  it('has only the catalogue, without people, rooms, bids or the signed-in user', async () => {
    const client = new QueryClient();
    client.setQueryData(keys.auctions, [auction, sold]);
    client.setQueryData(keys.auction('auc-1'), auction);
    client.setQueryData(keys.bids('auc-1'), [{ id: 'bid-secret', bidderName: 'Ana Secret' }]);
    client.setQueryData(keys.bidOn('user-secret'), ['auction-secret']);
    client.setQueryData(keys.me('token-secret'), { email: 'secret@example.com' });
    client.getMutationCache().build(client, { mutationKey: ['secret'] });
    await save(client);
    await vi.waitFor(() => expect(stored()).toContain('Test bike'));

    const copy = JSON.parse(stored()!);
    expect(copy.clientState.queries.map((query: { queryKey: unknown }) => query.queryKey)).toEqual([['auctions']]);
    expect(copy.clientState.mutations).toEqual([]);
    expect(stored()).not.toMatch(/secret|sellerId|sellerName|leaderId|winner/i);
  });

  it('comes back in the next visit, and not after 24 hours or in another version of the app', async () => {
    await previousVisit(23 * HOUR);
    expect((await restored())?.map((item) => item.title)).toEqual(['Test bike', 'Sold camera']);

    expect(await restored('1.1.0')).toBeUndefined();
    expect(stored()).toBeNull();

    await previousVisit(CATALOG_MAX_AGE_MS + 1000);
    expect(await restored()).toBeUndefined();
  });

  it('does not get younger when the app opens again without a connection', async () => {
    await previousVisit(23 * HOUR);
    const before = JSON.parse(stored()!).timestamp;
    const client = new QueryClient();
    await persistQueryClientRestore({ queryClient: client, ...catalogPersistence('1.0.0', 0) });
    // A failed reload and an event about one auction must neither erase the copy nor make it look new.
    await client.fetchQuery({ queryKey: keys.auctions, queryFn: () => Promise.reject(new Error('offline')), retry: false }).catch(() => undefined);
    applyEvent(client, { type: 'price', auctionId: 'auc-1', currentPrice: 300, bidCount: 2, leaderId: 'x', version: 9 });
    await save(client);

    await vi.waitFor(() => expect(stored()).toContain('300'));
    expect(JSON.parse(stored()!).timestamp).toBe(before);
    expect(stored()).not.toMatch(/leaderId/);
  });
});

describe('screens with the stored catalogue (GPW-231)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(async () => {
    listAuctions.mockReset();
    auctionsBidOn.mockReset().mockResolvedValue(['auc-1']);
    me.mockResolvedValue({ id: 'buyer', email: 'b@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER'], cardVerified: true });
    await previousVisit(HOUR);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    container = document.createElement('div');
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    useSessionStore.getState().clear();
  });

  const open = (page: React.ReactNode) =>
    act(async () =>
      root.render(
        <PersistQueryClientProvider client={client} persistOptions={catalogPersistence('1.0.0', 0)}>
          <MemoryRouter>{page}</MemoryRouter>
        </PersistQueryClientProvider>,
      ),
    );
  const text = () => container.textContent ?? '';

  it('shows the last list as not up to date when the API does not answer, and the new one after a retry', async () => {
    listAuctions.mockRejectedValueOnce(new Error('502'));
    await open(<AuctionList />);

    await vi.waitFor(() => expect(text()).toContain('No pudimos actualizar las subastas.'));
    expect(text()).toContain('Test bike');
    expect(text()).toContain('Sold camera');
    expect(text()).toContain('Esta es la última lista que viste.');
    expect(text()).not.toContain('No pudimos cargar las subastas.');

    listAuctions.mockResolvedValue([{ ...auction, currentPrice: 350 }]);
    await act(async () => container.querySelector<HTMLButtonElement>('.toast button')!.click());
    await vi.waitFor(() => expect(text()).toContain('$350'));
    expect(text()).not.toContain('No pudimos actualizar');
    expect(text()).toContain('1 subasta recibe pujas');
  });

  it('stays on screen when the reload fails, instead of a blank page', async () => {
    listAuctions.mockRejectedValue(new Error('500'));
    // As in the app: the screen loads apart, so the copy is already in memory when the list appears.
    await persistQueryClientRestore({ queryClient: client, ...catalogPersistence('1.0.0', 0) });
    await open(<AuctionList />);
    await vi.waitFor(() => expect(text()).toContain('No pudimos actualizar las subastas.'));

    // A counter that is not a number is never equal to itself: the list would be painted without end.
    expect(client.getQueryState(keys.auctions)?.errorUpdateCount).toBe(1);
    await act(async () => new Promise((resolve) => setTimeout(resolve, 1200)));
    expect(text()).toContain('Test bike');

    listAuctions.mockResolvedValue([auction]);
    await act(async () => container.querySelector<HTMLButtonElement>('.toast button')!.click());
    await vi.waitFor(() => expect(client.getQueryState(keys.auctions)?.dataUpdateCount).toBe(1));
  });

  it('asks the API again even when the copy was stored a moment ago', async () => {
    await previousVisit(1000);
    client.setDefaultOptions({ queries: { staleTime: 5_000, retry: false } });
    listAuctions.mockResolvedValue([{ ...auction, currentPrice: 350 }]);
    await open(<AuctionList />);

    await vi.waitFor(() => expect(text()).toContain('$350'));
    expect(text()).toContain('1 subasta recibe pujas');
  });

  it('says that the list is the last one while the API answers', async () => {
    listAuctions.mockReturnValue(new Promise(() => undefined));
    await open(<AuctionList />);

    await vi.waitFor(() => expect(text()).toContain('Test bike'));
    expect(text()).toContain('La estamos actualizando.');
    expect(container.querySelector('.toast')).toBeNull();
  });

  it('marks the list as soon as the browser loses the network', async () => {
    listAuctions.mockResolvedValue([auction]);
    await open(<AuctionList />);
    await vi.waitFor(() => expect(text()).toContain('1 subasta recibe pujas'));

    act(() => void window.dispatchEvent(new Event('offline')));
    expect(text()).toContain('Sin conexión.');
    expect(text()).toContain('Test bike');
    act(() => void window.dispatchEvent(new Event('online')));
    await vi.waitFor(() => expect(text()).not.toContain('Sin conexión.'));
  });

  it('does not tell a winning buyer that they were outbid: the account waits for the API', async () => {
    useSessionStore.getState().setToken('test-token');
    let answer: (list: Auction[]) => void = () => undefined;
    listAuctions.mockReturnValue(new Promise<Auction[]>((resolve) => (answer = resolve)));
    await open(<Account />);

    await vi.waitFor(() => expect(text()).toContain('Cargando tus pujas…'));
    expect(text()).not.toMatch(/Te superaron|Todavía no has pujado|No has publicado/);

    await act(async () => answer([auction]));
    await vi.waitFor(() => expect(text()).toContain('Vas ganando'));
  });
});
