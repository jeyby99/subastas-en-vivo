import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { CardFields, CardResult } from '../lib/stripe';
import { Card } from './Card';

const mocks = vi.hoisted(() => ({
  isDemo: false,
  cardVerified: false,
  start: vi.fn(),
  refresh: vi.fn(),
  open: vi.fn(),
}));

vi.mock('../api', () => ({
  get isDemo() {
    return mocks.isDemo;
  },
  api: { startCardRegistration: mocks.start },
}));
vi.mock('../lib/stripe', () => ({ openCardFields: mocks.open }));
vi.mock('../lib/session', () => ({
  useSession: () => ({ user: { id: 'u1', cardVerified: mocks.cardVerified }, token: 'jwt', ready: true, refresh: mocks.refresh }),
}));

const registration = { clientSecret: 'seti_1_secret_1', publishableKey: 'pk_test_1' };

describe('Card (GPW-66)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let confirm: ReturnType<typeof vi.fn<() => Promise<CardResult>>>;
  let fields: CardFields;
  let events: { onReady(): void; onFailed(): void };

  beforeEach(() => {
    vi.useFakeTimers();
    mocks.isDemo = false;
    mocks.cardVerified = false;
    mocks.start.mockReset().mockResolvedValue(registration);
    mocks.refresh.mockReset().mockResolvedValue({ cardVerified: true });
    confirm = vi.fn<() => Promise<CardResult>>().mockResolvedValue({ accepted: true });
    fields = {
      mount: vi.fn((_box, given) => {
        events = given;
      }),
      setTheme: vi.fn(),
      confirm,
      destroy: vi.fn(),
    };
    mocks.open.mockReset().mockResolvedValue(fields);
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    container.remove();
    vi.useRealTimers();
  });

  const settle = (ms = 0) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
  async function open(from?: string) {
    await act(async () =>
      root.render(
        <QueryClientProvider client={new QueryClient()}>
          <MemoryRouter initialEntries={[{ pathname: '/cuenta/tarjeta', state: from ? { from } : null }]}>
            <Routes>
              <Route path="/cuenta/tarjeta" element={<Card />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
    await settle(1);
  }
  async function openReady(from?: string) {
    await open(from);
    await act(async () => events.onReady());
  }
  const text = () => container.textContent ?? '';
  const button = (name: string) => [...container.querySelectorAll('button')].find((each) => each.textContent?.includes(name));
  const save = () => act(async () => button('Guardar tarjeta')!.click());

  it('opens the fields of Stripe with the registration of the API, and waits for them', async () => {
    await open();
    expect(mocks.start).toHaveBeenCalledExactlyOnceWith('jwt');
    expect(mocks.open).toHaveBeenCalledWith(registration, 'light');
    expect(button('Guardar tarjeta')?.disabled).toBe(true);

    await act(async () => events.onReady());
    expect(button('Guardar tarjeta')?.disabled).toBe(false);
    expect(text()).toContain('nunca una real');
    expect(text()).toContain('se cobre en ella');
  });

  it.each([
    ['/subastas/auc-1', '/subastas/auc-1', 'Volver a la subasta'],
    [undefined, '/subastas', 'Ver subastas'],
    ['https://example.com', '/subastas', 'Ver subastas'],
  ])('goes back to the auction that asked for the card: %s', async (from, href, name) => {
    mocks.refresh.mockResolvedValue({ cardVerified: true });
    await openReady(from);
    await act(async () => button('Guardar tarjeta')!.click());
    await settle(10);

    const link = [...container.querySelectorAll('a.btn')].find((each) => each.textContent === name);
    expect(link?.getAttribute('href')).toBe(href);
  });

  it('says verified only when the API does, not when Stripe accepts the card', async () => {
    mocks.refresh.mockResolvedValueOnce({ cardVerified: false }).mockRejectedValueOnce(new Error('offline'));
    await openReady();
    await save();
    await settle();
    expect(text()).toContain('Esperando la confirmación');
    expect(text()).not.toContain('Tarjeta verificada');

    await settle(2_000); // this check fails, and it is not an answer
    expect(text()).toContain('Esperando la confirmación');
    await settle(2_000);
    expect(text()).toContain('Tarjeta verificada');
    expect(mocks.refresh).toHaveBeenCalledTimes(3);
    expect(document.activeElement).toBe(container.querySelector('.card-step'));
  });

  it('shows why the card was declined and takes another one with the same registration', async () => {
    confirm.mockResolvedValueOnce({ accepted: false, message: 'Tu tarjeta fue rechazada.' });
    await openReady();
    await save();
    await settle();
    expect(container.querySelector('[role=alert]')?.textContent).toBe('Tu tarjeta fue rechazada.');
    expect(mocks.refresh).not.toHaveBeenCalled();

    await save();
    await settle();
    expect(text()).toContain('Tarjeta verificada');
    expect(mocks.start).toHaveBeenCalledTimes(1);
  });

  it('offers to check again when the confirmation is late, without asking for the card', async () => {
    mocks.refresh.mockResolvedValue({ cardVerified: false });
    await openReady();
    await save();
    await settle(20_000);
    expect(mocks.refresh).toHaveBeenCalledTimes(10);
    expect(text()).toContain('la confirmación está tardando');

    mocks.refresh.mockResolvedValue({ cardVerified: true });
    await act(async () => button('Comprobar otra vez')!.click());
    await settle();
    expect(text()).toContain('Tarjeta verificada');
    expect(confirm).toHaveBeenCalledTimes(1);
  });

  it('does not say that a new card is verified when there was one before', async () => {
    mocks.cardVerified = true;
    await openReady();
    expect(text()).toContain('sigue activa');
    await save();
    await settle();
    expect(text()).toContain('Reemplaza a la anterior');
    expect(mocks.refresh).not.toHaveBeenCalled();
  });

  it('sends the card once with a double click', async () => {
    confirm.mockReturnValue(new Promise(() => undefined));
    await openReady();
    await act(async () => {
      button('Guardar tarjeta')!.click();
      button('Guardar tarjeta')!.click();
    });
    expect(confirm).toHaveBeenCalledTimes(1);
  });

  it('keeps the form when Stripe cannot be reached', async () => {
    confirm.mockRejectedValueOnce(new Error('network'));
    await openReady();
    await save();
    await settle();
    expect(text()).toContain('No pudimos hablar con Stripe');
    expect(button('Guardar tarjeta')?.disabled).toBe(false);
  });

  it('explains that the registration is not available, and tries again', async () => {
    mocks.start.mockRejectedValueOnce({ code: 'PAYMENTS_UNAVAILABLE', message: 'Off' });
    await open();
    expect(text()).toContain('no está disponible');
    await act(async () => button('Reintentar')!.click());
    await settle(1);
    expect(mocks.open).toHaveBeenCalledTimes(1);
  });

  it('says how long to wait over the request limit, and lets the person try again only then', async () => {
    const message = 'Demasiadas solicitudes. Espera 30 segundos e intenta de nuevo.';
    mocks.start.mockRejectedValueOnce({ code: 'TOO_MANY_REQUESTS', message, params: { retryAfterSeconds: 30 } });
    await open();
    expect(text()).toContain(message);
    expect(text()).not.toContain('no está disponible');
    expect(button('Reintentar')?.disabled).toBe(true);
    await settle(31_000);
    expect(button('Reintentar')?.disabled).toBe(false);
    await act(async () => button('Reintentar')!.click());
    await settle(1);
    expect(mocks.open).toHaveBeenCalledTimes(1);
  });

  it.each([
    ['Stripe.js does not load', async () => void mocks.open.mockRejectedValueOnce(new Error('blocked')), async () => undefined],
    ['its fields fail', async () => undefined, () => act(async () => events.onFailed())],
  ])('offers another try when %s', async (_, before, after) => {
    await before();
    await open();
    await after();
    expect(text()).toContain('No pudimos abrir el formulario seguro');
    await act(async () => button('Reintentar')!.click());
    await settle(1);
    await act(async () => events.onReady());
    expect(button('Guardar tarjeta')?.disabled).toBe(false);
  });

  it('stops asking and closes the fields when the person leaves', async () => {
    mocks.refresh.mockResolvedValue({ cardVerified: false });
    await openReady();
    await save();
    await settle();
    await act(async () => root.render(null));
    await settle(10_000);
    expect(mocks.refresh).toHaveBeenCalledTimes(1);
    expect(fields.destroy).toHaveBeenCalled();
  });

  it('does not call the API in the prototype', async () => {
    mocks.isDemo = true;
    await open();
    expect(text()).toContain('El prototipo no registra tarjetas');
    expect(mocks.start).not.toHaveBeenCalled();
  });
});
