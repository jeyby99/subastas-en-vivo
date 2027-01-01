// The declined payment (GPW-206) with the real session, queries and events: only the API and Stripe are fake.
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Auction, PendingPayment, User } from '../api';
import { applyEvent } from '../lib/queries';
import { useSessionStore } from '../stores/session';
import { Account } from './Account';
import { AuctionRoom } from './AuctionRoom';
import { Card } from './Card';

const { api, stripe } = vi.hoisted(() => ({
  api: {
    me: vi.fn(),
    listAuctions: vi.fn(),
    getAuction: vi.fn(),
    bidHistory: vi.fn(),
    auctionsBidOn: vi.fn(() => Promise.resolve(['cam', 'cof'])),
    placeBid: vi.fn(),
    startCardRegistration: vi.fn(),
    watchAuction: vi.fn(),
    watchConnection: () => () => undefined,
  },
  stripe: { confirm: vi.fn() },
}));
vi.mock('../api', () => ({
  api,
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
  isDemo: false,
}));
vi.mock('../lib/stripe', () => ({
  openCardFields: () =>
    Promise.resolve({
      mount: (_box: unknown, { onReady }: { onReady(): void }) => onReady(),
      setTheme: () => undefined,
      confirm: stripe.confirm,
      destroy: () => undefined,
    }),
}));

const HOUR = 60 * 60_000;
// After the real start of the test: a list older than the app is a stored copy (GPW-231).
const NOW = Date.parse('2099-12-29T15:00:00Z');
const inHours = (hours: number) => new Date(NOW + hours * HOUR).toISOString();

const won = (id: string, title: string, amount: number, fields: Partial<Auction> = {}): Auction => ({
  id, sellerId: 'seller', sellerName: 'Ana', sellerCity: 'Quito', title, description: '', category: 'CAMERAS',
  imageUrl: null, startingPrice: 60, currentPrice: amount, minimumRaise: 5, bidCount: 3, watchers: 0,
  status: 'CLOSED', closesAt: inHours(-1), leaderId: 'buyer', winnerBidId: 'b1', outcome: 'PENDING',
  winner: { id: 'buyer', displayName: 'Jhon A.' }, finalPrice: amount, paymentStatus: 'FAILED', version: 7,
  createdAt: inHours(-9), ...fields,
});
const owe = ({ id, title, finalPrice, paymentStatus }: Auction, hours: number): PendingPayment => ({
  auctionId: id, title, amount: finalPrice!, deadline: inHours(hours), paymentStatus: paymentStatus as 'FAILED' | 'PENDING',
});

describe('A declined payment (GPW-206)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let client: QueryClient;
  let auctions: Record<string, Auction>;
  let owed: PendingPayment[];
  let verified: boolean;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    auctions = { cam: won('cam', 'Cámara', 115), cof: won('cof', 'Cafetera', 150) };
    owed = [owe(auctions.cam!, 10)];
    verified = true;
    useSessionStore.setState({ token: 'jwt', expired: false });
    api.me.mockReset().mockImplementation(async (): Promise<User> => ({
      id: 'buyer', email: 'b@example.com', displayName: 'Jhon A.', city: 'Quito', roles: ['BUYER'], cardVerified: verified, pendingPayments: owed,
    }));
    api.listAuctions.mockReset().mockImplementation(async () => Object.values(auctions));
    api.getAuction.mockReset().mockImplementation(async (id: string) => auctions[id]);
    api.bidHistory.mockReset().mockResolvedValue([{ id: 'b1', bidderId: 'buyer', bidderName: 'Jhon A.', amount: 115, status: 'WON', idempotencyKey: 'k', createdAt: inHours(-2) }]);
    api.placeBid.mockReset();
    api.startCardRegistration.mockReset().mockImplementation(async () => ({ clientSecret: 's', publishableKey: 'pk_test_1' }));
    api.watchAuction.mockReset().mockReturnValue(() => undefined);
    stripe.confirm.mockReset().mockResolvedValue({ accepted: true });
    container = document.createElement('div');
    document.body.append(container);
    client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
    useSessionStore.setState({ token: null, expired: false });
    vi.useRealTimers();
  });

  const settle = (ms = 0) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
  async function open(path: string) {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route path="/cuenta" element={<Account />} />
              <Route path="/cuenta/tarjeta" element={<Card />} />
              <Route path="/subastas/:id" element={<AuctionRoom />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
    for (let round = 0; round < 4; round += 1) await settle(5);
  }
  /** The API changes an auction, and publishes it. */
  async function change(id: string, fields: Partial<Auction>, stillOwed: PendingPayment[]) {
    const auction = { ...auctions[id]!, ...fields, version: auctions[id]!.version + 1 };
    auctions[id] = auction;
    owed = stillOwed;
    await act(async () => applyEvent(client, { type: 'status', auctionId: id, ...auction }));
    await settle(5);
    await settle(5);
  }
  const text = () => (container.textContent ?? '').replace(/\s+/g, ' ');
  const button = (name: string) => [...container.querySelectorAll('button')].find((each) => each.textContent?.includes(name));
  const pay = () => container.querySelector('a[href="/cuenta/tarjeta"].btn');
  const save = async () => {
    await act(async () => button('Guardar tarjeta')!.click());
    await settle(5);
    await settle(5);
  };

  describe('in the room', () => {
    it('tells the winner the price, the deadline, that there is no penalty, and how to pay', async () => {
      await open('/subastas/cam');
      expect(text()).toMatch(/No pudimos cobrar \$115\. Paga antes del .+ dic, \d\d:\d\d\. No hay penalización\./);
      expect(pay()?.textContent).toBe('Cambiar tarjeta y pagar');

      auctions.cam = { ...auctions.cam!, version: 8 };
      await change('cam', { paymentStatus: 'PENDING' }, [{ ...owed[0]!, paymentStatus: 'PENDING' }]);
      expect(text()).toContain('Estamos cobrando $115 en tu tarjeta nueva.');
      expect(pay()).toBeNull();

      await change('cam', { paymentStatus: 'SUCCEEDED', outcome: 'SOLD' }, []);
      expect(text()).toContain('Pago confirmado. ¡Es tuyo!');
    });

    it('takes the button away when the time ends', async () => {
      await open('/subastas/cam');
      await change('cam', { outcome: 'CLOSED_WITHOUT_SALE' }, []);
      expect(text()).toContain('Se acabó el tiempo para pagar. La subasta cerró sin venta y no se cobró nada.');
      expect(text()).toContain('Última puja');
      expect(pay()).toBeNull();
    });

    it('asks the API again after the deadline when no event arrives', async () => {
      owed = [owe(auctions.cam!, 1)];
      await open('/subastas/cam');
      auctions.cam = { ...auctions.cam!, outcome: 'CLOSED_WITHOUT_SALE', version: 8 };
      owed = [];
      await settle(HOUR);
      expect(pay()).not.toBeNull();
      await settle(5_000);
      await settle(5);
      expect(text()).toContain('Se acabó el tiempo para pagar');
    });

    it('replaces the bid form in every room, and gives it back without a reload', async () => {
      auctions.bike = won('bike', 'Bici', 240, { status: 'OPEN', closesAt: inHours(3), winner: null, finalPrice: null, paymentStatus: null, leaderId: 'x' });
      await open('/subastas/bike');
      expect(text()).toContain('Todavía no puedes pujar: tu pago de $115 por «Cámara» está pendiente.');
      expect(pay()?.textContent).toBe('Ir al pago');
      expect(container.querySelector('.bid-form')).toBeNull();
      expect(api.watchAuction).toHaveBeenCalledWith('cam', expect.any(Function));

      await change('cam', { paymentStatus: 'SUCCEEDED', outcome: 'SOLD' }, []);
      expect(container.querySelector('.bid-form')).not.toBeNull();
      expect(text()).not.toContain('Todavía no puedes pujar');
    });

    it('shows the way to pay when the API rejects the bid first', async () => {
      const debt = owed;
      owed = [];
      auctions.bike = won('bike', 'Bici', 240, { status: 'OPEN', closesAt: inHours(3), winner: null, finalPrice: null, paymentStatus: null, leaderId: 'x' });
      await open('/subastas/bike');
      owed = debt;
      api.placeBid.mockRejectedValue({ code: 'PAYMENT_PENDING', message: 'Tienes un pago pendiente.', params: { auctionId: 'cam' } });
      await act(async () => container.querySelector<HTMLButtonElement>('.bid-form button')!.click());
      await settle(5);
      await settle(5);
      expect(text()).toContain('tu pago de $115 por «Cámara» está pendiente');
      expect(container.querySelector('.bid-form')).toBeNull();
    });
  });

  describe('in the account', () => {
    it('shows every purchase with its price and deadline, and one button for all', async () => {
      owed = [owe(auctions.cam!, 10), owe(auctions.cof!, 20)];
      await open('/cuenta');
      expect(text()).toContain('No pudimos cobrar 2 compras');
      expect(text()).toMatch(/Cámara, \$115: hasta el .+Cafetera, \$150: hasta el .+No hay penalización/);
      expect(container.querySelectorAll('a[href="/cuenta/tarjeta"].btn')).toHaveLength(1);
      expect(pay()?.textContent).toBe('Cambiar tarjeta y pagar $265');
      expect(text()).toContain('$115 · Pago pendiente');
    });

    it('keeps the session when the API says that there are too many requests', async () => {
      await open('/cuenta');
      api.me.mockRejectedValue({ code: 'TOO_MANY_ATTEMPTS', message: 'Slow down' });
      await act(async () => void client.invalidateQueries({ queryKey: ['me'] }));
      await settle(5);
      expect(useSessionStore.getState().token).toBe('jwt');
      expect(text()).toContain('No pudimos cobrar $115');
    });
  });

  describe('with a new card', () => {
    it('says what will be charged before the button, without what is already being charged', async () => {
      auctions.cof = { ...auctions.cof!, paymentStatus: 'PENDING' };
      owed = [owe(auctions.cam!, 10), owe(auctions.cof!, 20)];
      await open('/cuenta/tarjeta');
      expect(text()).toContain('Se cobrará ahora en esta tarjeta');
      expect(text()).toContain('El cobro de $150 por «Cafetera» ya está en curso y no está en el total.');
      expect(text()).toContain('que se cobren ahora $115 en ella');
      expect(button('Guardar tarjeta y pagar $115')?.disabled).toBe(false);
      const order = container.querySelector('.to-pay')!.compareDocumentPosition(button('Guardar tarjeta')!);
      expect(order & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('says that it is paid only when the API does', async () => {
      await open('/cuenta/tarjeta');
      await save();
      expect(text()).toContain('Estamos intentando el cobro otra vez');
      await change('cam', { paymentStatus: 'PENDING' }, [{ ...owed[0]!, paymentStatus: 'PENDING' }]);
      expect(text()).toContain('Estamos intentando el cobro otra vez');
      expect(text()).not.toContain('Pago confirmado');
      await change('cam', { paymentStatus: 'SUCCEEDED', outcome: 'SOLD' }, []);
      expect(text()).toContain('Pago confirmado«Cámara» es tuyo por $115.');
    });

    it('shows one paid and another declined, and takes another card for the second', async () => {
      const [camera, coffee] = [owe(auctions.cam!, 10), owe(auctions.cof!, 20)];
      owed = [camera, coffee];
      await open('/cuenta/tarjeta');
      expect(text()).toContain('Total $265');
      await save();
      await change('cam', { paymentStatus: 'PENDING' }, owed);
      await change('cof', { paymentStatus: 'PENDING' }, owed);
      await change('cam', { paymentStatus: 'SUCCEEDED', outcome: 'SOLD' }, [{ ...coffee, paymentStatus: 'PENDING' }]);
      expect(button('Usar otra tarjeta')).toBeUndefined();
      await change('cof', { paymentStatus: 'FAILED' }, [coffee]);
      expect(text()).toContain('Pago confirmado');
      expect(text()).toContain('No pudimos cobrar $150');

      await act(async () => button('Usar otra tarjeta')!.click());
      await settle(5);
      await settle(5);
      expect(api.startCardRegistration).toHaveBeenCalledTimes(2);
      expect(button('Guardar tarjeta y pagar $150')).toBeDefined();
      expect(text()).not.toContain('Cámara');
    });

    it('asks again while a charge is in progress, when the first answer was older than its event', async () => {
      const declined = owed;
      owed = [{ ...declined[0]!, paymentStatus: 'PENDING' }];
      await open('/cuenta/tarjeta');
      expect(text()).toContain('El cobro de $115 por «Cámara» ya está en curso');
      owed = declined;
      await settle(2_000);
      await settle(5);
      expect(text()).not.toContain('ya está en curso');
      expect(button('Guardar tarjeta y pagar $115')).toBeDefined();
    });

    it('asks again ten times at most, and never when no charge is in progress', async () => {
      await open('/cuenta/tarjeta');
      const before = api.me.mock.calls.length;
      await settle(60_000);
      expect(api.me).toHaveBeenCalledTimes(before);

      await change('cam', { paymentStatus: 'PENDING' }, [{ ...owed[0]!, paymentStatus: 'PENDING' }]);
      const charging = api.me.mock.calls.length;
      await settle(60_000);
      expect(api.me).toHaveBeenCalledTimes(charging + 10);
    });

    it('waits for the purchases before it takes the card', async () => {
      let answer: (auction: Auction) => void = () => undefined;
      api.getAuction.mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));
      await open('/cuenta/tarjeta');
      expect(button('Guardar tarjeta')).toBeUndefined();
      await act(async () => answer(auctions.cam!));
      await settle(5);
      expect(button('Guardar tarjeta y pagar $115')).toBeDefined();
    });

    it('says that it was too late when the time ended with the page open', async () => {
      await open('/cuenta/tarjeta');
      await change('cam', { outcome: 'CLOSED_WITHOUT_SALE' }, []);
      expect(text()).toContain('«Cámara» cerró sin venta y no se cobró nada.');
      expect(text()).not.toContain('Se cobrará ahora');
      await save();
      expect(text()).toContain('El tiempo para pagar ya había terminado');
      expect(text()).toContain('Tu tarjeta quedó guardada, pero no se cobró nada');
    });

    it('finds the result without events, and offers to check again when it is late', async () => {
      await open('/cuenta/tarjeta');
      await save();
      for (let check = 0; check < 11; check += 1) await settle(2_000);
      expect(text()).toContain('El cobro está tardando');
      auctions.cam = { ...auctions.cam!, outcome: 'SOLD', paymentStatus: 'SUCCEEDED', version: 9 };
      await act(async () => button('Comprobar otra vez')!.click());
      await settle(2_000);
      await settle(5);
      expect(text()).toContain('Pago confirmado');
    });
  });
});
