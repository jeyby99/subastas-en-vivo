import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it } from 'vitest';
import type { Auction } from '../api';
import { AuctionCard } from './AuctionCard';

const NOW = Date.parse('2026-12-09T15:00:00Z');
const PAST = new Date(NOW - 60_000).toISOString();

function make(overrides: Partial<Auction> = {}): Auction {
  return {
    id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Quito', title: 'Bike', description: '',
    category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 260, minimumRaise: 5, bidCount: 3, watchers: 0,
    status: 'CLOSED', closesAt: PAST, leaderId: 'ana', winnerBidId: 'b9', outcome: 'PENDING',
    winner: { id: 'ana', displayName: 'Ana' }, finalPrice: 260, paymentStatus: 'PENDING', version: 5, createdAt: PAST,
    ...overrides,
  };
}

describe('AuctionCard result', () => {
  let root: Root | undefined;
  let container: HTMLDivElement;

  afterEach(async () => {
    if (root) await act(async () => root?.unmount());
    container?.remove();
  });

  async function render(auction: Auction) {
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
    await act(async () => root?.render(<MemoryRouter><AuctionCard auction={auction} now={NOW} /></MemoryRouter>));
  }

  const badge = () => container.querySelector('.badge');
  const line = () => container.querySelector('.card-result')?.textContent;

  it('shows the final price and the winner of a closed auction', async () => {
    await render(make());
    expect(badge()?.textContent).toBe('Cerrada');
    expect(line()).toBe('Precio final $260 · Ganó Ana');
  });

  it('shows an auction closed without bids as without sale', async () => {
    await render(make({ outcome: 'CLOSED_WITHOUT_SALE', winner: null, finalPrice: null, paymentStatus: null }));
    expect(badge()?.textContent).toBe('Sin venta');
    expect(badge()?.className).toContain('badge-unsold');
    expect(line()).toBe('Sin venta');
  });

  it('shows a paid auction as sold', async () => {
    await render(make({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED' }));
    expect(badge()?.textContent).toBe('Vendida');
    expect(line()).toBe('Vendida · $260 · Ana');
  });

  it('shows Closing and no result before the server confirms the close', async () => {
    await render(make({ status: 'OPEN', winner: null, finalPrice: null, winnerBidId: null, paymentStatus: null }));
    expect(badge()?.textContent).toBe('Cerrando…');
    expect(line()).toBe('Cerrando…');
  });

  it('shows no result line while the auction is live', async () => {
    await render(make({ status: 'OPEN', closesAt: new Date(NOW + 3_600_000).toISOString(), winner: null, finalPrice: null }));
    expect(badge()?.textContent).toBe('En vivo');
    expect(line()).toBeUndefined();
  });
});
