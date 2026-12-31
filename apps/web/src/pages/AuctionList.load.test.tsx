// The header of the list before and after the API answers, with the real queries: only the API is fake.
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuctionList } from './AuctionList';

const { listAuctions } = vi.hoisted(() => ({ listAuctions: vi.fn() }));
vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, listAuctions } };
});

describe('AuctionList header (GPW-226)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(() => {
    listAuctions.mockReset();
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    container = document.createElement('div');
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
  });

  const open = (address = '/subastas') =>
    act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MemoryRouter initialEntries={[address]}>
            <AuctionList />
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
  const text = () => container.textContent ?? '';

  it('does not count the auctions while they load', async () => {
    listAuctions.mockReturnValue(new Promise(() => undefined));
    await open();

    expect(text()).toContain('Cargando subastas…');
    expect(text()).not.toContain('0 subastas');
  });

  it('does not say that there are no auctions when the list fails', async () => {
    listAuctions.mockRejectedValue({ code: 'TOO_MANY_REQUESTS', message: 'Espera 42 segundos.', params: { retryAfterSeconds: 42 } });
    await open();

    await vi.waitFor(() => expect(text()).toContain('Espera 42 segundos.'));
    expect(text()).not.toContain('0 subastas');
  });

  it('says 0 when the API answers with an empty list', async () => {
    listAuctions.mockResolvedValue([]);
    await open();

    await vi.waitFor(() => expect(text()).toContain('0 subastas reciben pujas en este momento.'));
  });

  it('only speaks of a search when the person searched or chose a category', async () => {
    listAuctions.mockResolvedValue([]);
    await open();
    await vi.waitFor(() => expect(text()).toContain('Ahora no hay subastas abiertas.'));
    expect(text()).not.toContain('tu búsqueda');
    expect(container.querySelector('.no-results a')?.getAttribute('href')).toBe('/vender');

    await act(async () => container.querySelectorAll<HTMLButtonElement>('.chip')[1]!.click());
    expect(text()).toContain('No hay subastas que coincidan con tu búsqueda.');
    expect(container.querySelector('.no-results a')?.getAttribute('href')).toBe('/subastas');
  });

  it('speaks of the search that comes in the address', async () => {
    listAuctions.mockResolvedValue([]);
    await open('/subastas?q=bici');

    await vi.waitFor(() => expect(text()).toContain('No hay subastas que coincidan con tu búsqueda.'));
  });
});
