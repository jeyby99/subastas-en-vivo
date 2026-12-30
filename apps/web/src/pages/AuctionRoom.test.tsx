import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuctionRoom } from './AuctionRoom';

const { auction, history, user, connection, placeBid, useWatchAuction, useClosingFallback } = vi.hoisted(() => ({
  auction: {
    id: 'auc-1', sellerId: 'seller', sellerName: 'Seller', sellerCity: 'Cuenca', title: 'Test bike',
    description: 'A test auction', category: 'BIKES', imageUrl: null, startingPrice: 180, currentPrice: 240,
    minimumRaise: 5, bidCount: 3, watchers: 18, status: 'OPEN', closesAt: '2099-01-01T00:00:00.000Z',
    leaderId: 'other', winnerBidId: null, version: 3, createdAt: '2026-01-01T00:00:00.000Z',
  },
  history: [] as Array<Record<string, unknown>>,
  connection: { online: true },
  user: { id: 'buyer', email: 'buyer@example.com', displayName: 'Buyer', city: 'Quito', roles: ['BUYER'], cardVerified: true },
  placeBid: vi.fn(),
  useWatchAuction: vi.fn(),
  useClosingFallback: vi.fn(),
}));
const openAuction = structuredClone(auction);

vi.mock('../lib/queries', () => ({
  keys: { me: (token: string) => ['me', token], auction: (id: string) => ['auction', id], bids: (id: string) => ['auction', id, 'bids'] },
  addBid: (bids: unknown) => bids,
  useAuction: () => ({ data: auction, isPending: false, isError: false }),
  useBidHistory: () => ({ data: history }),
  useNow: () => Date.now(),
  useWatchAuction,
  useClosingFallback,
}));
vi.mock('../lib/connection', () => ({ useOnline: () => connection.online }));
vi.mock('../lib/session', () => ({ useSession: () => ({ user, token: 'test-token' }) }));
vi.mock('../api', () => ({
  api: { placeBid },
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value && 'message' in value,
  isDemo: false,
}));
vi.mock('../components/AuctionCard', () => ({
  Countdown: () => <span>Countdown</span>,
  ProductThumb: () => <div>Product</div>,
  StatusBadge: () => <span>Open</span>,
}));

const networkFailure = () => Promise.reject(new Error('Failed to fetch'));
const accepted = (amount: number) => Promise.resolve({ id: 'b1', amount });

describe('AuctionRoom', () => {
  let root: Root | undefined;
  let container: HTMLDivElement;
  let client: QueryClient;

  beforeEach(() => {
    placeBid.mockReset();
    useWatchAuction.mockReset();
  });

  afterEach(async () => {
    for (const key of Object.keys(auction)) delete (auction as Record<string, unknown>)[key];
    Object.assign(auction, structuredClone(openAuction));
    history.length = 0;
    connection.online = true;
    if (root) await act(async () => root?.unmount());
    root = undefined;
    client?.clear();
    container?.remove();
    vi.useRealTimers();
  });

  async function renderRoom() {
    container = document.createElement('div');
    document.body.append(container);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    root = createRoot(container);
    await rerenderRoom();
  }

  /** Renders the room again, as when the cached auction changes after a realtime event. */
  async function rerenderRoom() {
    await act(async () => root?.render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/subastas/auc-1']}>
          <Routes><Route path="/subastas/:id" element={<AuctionRoom />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    ));
  }

  async function bid(amount: number) {
    const input = container.querySelector<HTMLInputElement>('#bid-amount')!;
    // The native setter, so React sees a change even when the value was set before.
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, String(amount));
    await act(async () => {
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));
      container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });
  }

  /** Lets the mutation and its one automatic retry (1 s later) finish. */
  async function settle() {
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1500);
    });
  }

  const keysSent = () => placeBid.mock.calls.map((call) => call[3]);
  const toast = () => container.querySelector('.toast')?.textContent ?? '';
  const bidError = () => container.querySelector('#bid-error')?.textContent ?? '';
  const amountField = () => container.querySelector<HTMLInputElement>('#bid-amount')!;
  const price = () => container.querySelector('.price-xl')?.textContent ?? '';

  it('watches the auction of the room for realtime events', async () => {
    await renderRoom();

    expect(useWatchAuction).toHaveBeenCalledWith('auc-1');
  });

  it('associates an invalid bid message with the focused amount field', async () => {
    await renderRoom();

    await bid(1);

    const amount = container.querySelector<HTMLInputElement>('#bid-amount')!;
    expect(amount.getAttribute('aria-invalid')).toBe('true');
    expect(amount.getAttribute('aria-describedby')).toBe('bid-amount-error');
    expect(container.querySelector('[role="alert"]')?.textContent).toContain('$245');
    expect(placeBid).not.toHaveBeenCalled();
  });

  it('retries a network failure once with the same Idempotency-Key', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    placeBid.mockImplementationOnce(networkFailure).mockImplementationOnce(() => accepted(245));
    await renderRoom();

    await bid(245);
    await settle();

    expect(placeBid).toHaveBeenCalledTimes(2);
    expect(placeBid).toHaveBeenCalledWith('test-token', 'auc-1', 245, expect.any(String));
    expect(keysSent()[0]).toBe(keysSent()[1]);
    expect(toast()).toContain('Puja registrada');
  });

  it('reuses the key when the buyer sends the same amount after the retry also failed', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    placeBid.mockImplementation(networkFailure);
    await renderRoom();

    await bid(245);
    await settle();
    expect(bidError()).toContain('No pudimos enviar tu puja');

    placeBid.mockImplementation(() => accepted(245));
    await bid(245);
    await settle();

    expect(new Set(keysSent()).size).toBe(1);
  });

  it('starts a new key for a new amount or after a contract error', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    placeBid.mockImplementation(networkFailure);
    await renderRoom();

    await bid(245);
    await settle();
    await bid(250);
    await settle();
    expect(keysSent()[2]).not.toBe(keysSent()[0]);

    placeBid.mockReset();
    placeBid.mockImplementation(() => Promise.reject({ code: 'AUCTION_CLOSED', message: 'La subasta ya está cerrada.' }));
    await bid(250);
    await settle();
    await bid(250);
    await settle();

    expect(placeBid).toHaveBeenCalledTimes(2);
    expect(keysSent()[0]).not.toBe(keysSent()[1]);
  });

  describe('failed bid feedback (GPW-76)', () => {
    const tooLow = () =>
      Promise.reject({ code: 'BID_TOO_LOW', message: 'Tu puja es menor que la puja mínima.', params: { minimum: 260 } });

    it('keeps the reason next to the form and the server price after a rejected bid', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementation(() => Promise.reject({ code: 'AUCTION_CLOSED', message: 'La subasta ya está cerrada.' }));
      await renderRoom();

      await bid(300);
      await settle();
      await act(async () => {
        await vi.advanceTimersByTimeAsync(6000);
      });

      expect(bidError()).toBe('La subasta ya está cerrada.');
      expect(container.querySelector('#bid-error')?.getAttribute('role')).toBe('alert');
      expect(amountField().getAttribute('aria-describedby')).toBe('bid-error');
      expect(price()).toBe('$240');
      expect(toast()).toBe('');
    });

    it('clears the reason when the buyer changes the amount', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementation(tooLow);
      await renderRoom();
      await bid(245);
      await settle();

      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(amountField(), '270');
      await act(async () => {
        amountField().dispatchEvent(new Event('input', { bubbles: true }));
      });

      expect(container.querySelector('#bid-error')).toBeNull();
    });

    it('shows the minimum of BID_TOO_LOW, puts it in the field and focuses it', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementation(tooLow);
      await renderRoom();

      await bid(245);
      await settle();

      expect(placeBid).toHaveBeenCalledTimes(1);
      expect(bidError()).toContain('puja mínima de $260');
      expect(amountField().value).toBe('260');
      expect(document.activeElement).toBe(amountField());
    });

    it('bids the server minimum with one more click', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementationOnce(tooLow).mockImplementationOnce(() => accepted(260));
      await renderRoom();
      await bid(245);
      await settle();

      await act(async () => {
        container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
      });
      await settle();

      expect(placeBid).toHaveBeenLastCalledWith('test-token', 'auc-1', 260, expect.any(String));
      expect(container.querySelector('#bid-error')).toBeNull();
    });

    it('shows a plain sentence, not the technical error, when the server fails', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementation(() => Promise.reject(new Error('POST /api/auctions/auc-1/bids failed with HTTP 500')));
      await renderRoom();

      await bid(245);
      await settle();

      expect(bidError()).toBe('No pudimos enviar tu puja. Intenta de nuevo.');
      expect(container.textContent).not.toContain('HTTP 500');
    });
  });

  describe('outbid notification (GPW-77)', () => {
    const status = () => container.querySelector('.bid-status');
    const myBid = { id: 'b1', auctionId: 'auc-1', bidderId: 'buyer', bidderName: 'Buyer', amount: 245, status: 'ACCEPTED', createdAt: '2026-01-01T00:00:00.000Z' };
    beforeEach(() => {
      history.push(myBid);
    });

    it('marks the bid outbid and shows an alert with the new price when another buyer takes the lead', async () => {
      Object.assign(auction, { leaderId: 'buyer' });
      await renderRoom();
      expect(status()?.className).toBe('bid-status leading');
      expect(toast()).toBe('');

      Object.assign(auction, { leaderId: 'other', currentPrice: 250, version: 4 });
      await rerenderRoom();

      expect(status()?.className).toBe('bid-status outbid');
      expect(container.querySelector('.toast')?.className).toBe('toast outbid');
      expect(container.querySelector('.toast')?.getAttribute('role')).toBe('alert');
      expect(toast()).toContain('Te superaron: la puja actual es $250.');
    });

    it('does not notify when the room opens with the buyer already outbid', async () => {
      await renderRoom();
      await rerenderRoom();

      expect(toast()).toBe('');
    });

    it('does not notify when the auction closes with another leader', async () => {
      Object.assign(auction, { leaderId: 'buyer' });
      await renderRoom();

      Object.assign(auction, { leaderId: 'other', closesAt: new Date(Date.now() - 1000).toISOString() });
      await rerenderRoom();

      expect(toast()).toBe('');
    });
  });

  describe('lost connection (GPW-78)', () => {
    it('warns the buyer and blocks bidding while offline', async () => {
      await renderRoom();

      connection.online = false;
      await rerenderRoom();
      await bid(245);

      expect(container.querySelector('[role="alert"]')?.textContent).toContain('Sin conexión');
      expect(container.querySelector<HTMLButtonElement>('.bid-form button')?.disabled).toBe(true);
      expect(placeBid).not.toHaveBeenCalled();
    });

    it('reloads the auction and says so when the connection is back', async () => {
      await renderRoom();
      const invalidate = vi.spyOn(client, 'invalidateQueries');
      connection.online = false;
      await rerenderRoom();

      connection.online = true;
      await rerenderRoom();

      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['auction', 'auc-1'] }, { throwOnError: true });
      expect(toast()).toContain('Conexión recuperada');
      expect(container.textContent).not.toContain('Sin conexión');
      expect(container.querySelector<HTMLButtonElement>('.bid-form button')?.disabled).toBe(false);
    });

    it('waits for the reload before it says the price is up to date and allows bids', async () => {
      await renderRoom();
      let finish!: () => void;
      const reload = new Promise<void>((resolve) => {
        finish = resolve;
      });
      const invalidate = vi.spyOn(client, 'invalidateQueries').mockReturnValue(reload);
      connection.online = false;
      await rerenderRoom();
      connection.online = true;
      await rerenderRoom();

      await bid(245);
      expect(container.textContent).not.toContain('El precio está actualizado');
      expect(placeBid).not.toHaveBeenCalled();
      // Without throwOnError, the promise also resolves when the reload fails.
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['auction', 'auc-1'] }, { throwOnError: true });

      await act(async () => finish());
      expect(toast()).toContain('El precio está actualizado');
      expect(container.querySelector<HTMLButtonElement>('.bid-form button')?.disabled).toBe(false);
    });

    it('does not say the price is up to date, and keeps bidding blocked, when the reload fails', async () => {
      await renderRoom();
      vi.spyOn(client, 'invalidateQueries').mockRejectedValue(new Error('503'));
      connection.online = false;
      await rerenderRoom();
      connection.online = true;
      await rerenderRoom();

      expect(container.textContent).not.toContain('El precio está actualizado');
      expect(container.querySelector<HTMLButtonElement>('.bid-form button')?.disabled).toBe(true);
    });

    it('does not count a bid the server did not confirm', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      placeBid.mockImplementation(networkFailure);
      await renderRoom();

      await bid(245);
      await settle();

      expect(price()).toBe('$240');
      expect(container.querySelector('.bid-status')).toBeNull();
      expect(container.querySelector('.history')?.textContent).not.toContain('$245');
      expect(bidError()).toContain('No pudimos enviar tu puja');
    });
  });

  describe('closed result (GPW-134)', () => {
    const past = new Date(Date.now() - 60_000).toISOString();
    const panel = () => container.querySelector('.bid-status')?.textContent ?? '';
    const closedWith = (fields: Record<string, unknown>) =>
      Object.assign(auction, {
        status: 'CLOSED', closesAt: past, currentPrice: 260, winnerBidId: 'b9', outcome: 'PENDING',
        winner: { id: 'buyer', displayName: 'Buyer' }, finalPrice: 260, paymentStatus: 'PENDING', ...fields,
      });

    it('says the result inside the bar of the phones (GPW-232, criterion 11)', async () => {
      const bar = () => container.querySelector('.bid-bar [role=status]')?.textContent;
      Object.assign(auction, { closesAt: new Date(Date.now() - 1000).toISOString() });
      await renderRoom();
      expect(bar()).toContain('Cerrando la subasta…');

      Object.assign(auction, { status: 'CLOSED', outcome: 'PENDING', finalPrice: 240, winner: { id: 'other', displayName: 'Carlos R.' } });
      await rerenderRoom();
      expect(bar()).toContain('Ganó Carlos R. con $240');

      Object.assign(auction, { outcome: 'CLOSED_WITHOUT_SALE', finalPrice: null, winner: null });
      await rerenderRoom();
      expect(bar()).toContain('Cerró sin pujas: no hubo venta.');
      expect(container.querySelector('.bid-bar form')).toBeNull();
    });

    it('shows Closing and no bid form or winner while the server has not confirmed the close', async () => {
      Object.assign(auction, { closesAt: past });
      await renderRoom();

      expect(panel()).toContain('Cerrando la subasta…');
      expect(container.querySelector('#bid-amount')).toBeNull();
      expect(container.textContent).not.toContain('Ganó');
    });

    it('reloads the auction when the closing event is late', async () => {
      Object.assign(auction, { closesAt: past });
      await renderRoom();

      expect(useClosingFallback).toHaveBeenCalledWith([auction], expect.any(Number), ['auction', 'auc-1']);
    });

    it('tells the winner the payment is pending, from the server winner and not the bid history', async () => {
      closedWith({});
      await renderRoom();

      expect(panel()).toContain('¡Ganaste! Pago pendiente de $260');
      expect(container.querySelector('#bid-amount')).toBeNull();
    });

    it('labels the price of a closed auction as the final price', async () => {
      closedWith({});
      await renderRoom();

      expect(container.querySelector('.bid-panel-head .label')?.textContent).toBe('Precio final');
    });

    it('tells everyone else who won', async () => {
      closedWith({ winner: { id: 'ana', displayName: 'Ana' } });
      await renderRoom();

      expect(panel()).toContain('Ganó Ana con $260');
    });

    it('shows an auction closed without bids as without sale', async () => {
      closedWith({ outcome: 'CLOSED_WITHOUT_SALE', winner: null, finalPrice: null, winnerBidId: null, paymentStatus: null });
      await renderRoom();

      expect(panel()).toContain('Cerró sin pujas: no hubo venta.');
    });

    it('confirms the payment to the winner of a sold auction', async () => {
      closedWith({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED' });
      await renderRoom();

      expect(panel()).toContain('Pago confirmado. ¡Es tuyo!');
    });
  });
});
