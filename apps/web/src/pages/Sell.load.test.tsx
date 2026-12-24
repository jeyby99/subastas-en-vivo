import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction } from '../api';
import { SellSuccess } from './Sell';

const { getAuction } = vi.hoisted(() => ({ getAuction: vi.fn() }));

vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, getAuction } };
});

const auction: Auction = {
  id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
  description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 180,
  minimumRaise: 5, bidCount: 0, watchers: 0, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z', leaderId: null,
  winnerBidId: null, outcome: 'PENDING', winner: null, finalPrice: null, version: 1, createdAt: '2026-01-01T00:00:00.000Z',
};

describe('SellSuccess when the published auction cannot be loaded', () => {
  let root: Root;
  let container: HTMLDivElement;

  beforeEach(() => {
    getAuction.mockReset().mockResolvedValue(auction);
    container = document.createElement('div');
    root = createRoot(container);
  });
  afterEach(() => act(async () => root.unmount()));

  const openPage = () =>
    act(async () =>
      root.render(
        <QueryClientProvider client={new QueryClient()}>
          <MemoryRouter initialEntries={['/vender/publicada/auc-1']}>
            <Routes><Route path="/vender/publicada/:id" element={<SellSuccess />} /></Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );

  it('offers to try again and says that the auction is saved', async () => {
    getAuction.mockRejectedValueOnce(new Error('GET /api/auctions/auc-1 failed with HTTP 502'));
    await openPage();
    await vi.waitFor(() => expect(container.textContent).toContain('No pudimos cargar la subasta.'));
    expect(container.textContent).toContain('Si la acabas de publicar, ya está guardada.');

    await act(async () => container.querySelector<HTMLButtonElement>('.empty button')!.click());

    await vi.waitFor(() => expect(container.querySelector('h1')?.textContent).toBe('¡Tu subasta está en vivo!'));
  });

  it('says that the auction does not exist when the API answers NOT_FOUND', async () => {
    getAuction.mockRejectedValue({ code: 'NOT_FOUND', message: 'La subasta no existe o ya no está disponible.' });
    await openPage();
    await vi.waitFor(() => expect(container.textContent).toContain('Esta subasta no existe.'));
    expect(container.querySelector('.empty button')).toBeNull();
  });
});
