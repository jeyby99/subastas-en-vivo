import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';

vi.mock('./lib/session', () => ({ SessionProvider: ({ children }: { children: ReactNode }) => children }));
vi.mock('./components/Layout', async () => {
  const { Outlet } = await import('react-router');
  return { Layout: () => <Outlet /> };
});
vi.mock('./pages/Account', () => ({
  Account: () => <p>Account route</p>,
  HowItWorks: () => <p>How it works route</p>,
  NotFound: () => <p>Not found route</p>,
}));
vi.mock('./pages/AuctionList', () => ({ AuctionList: () => <p>Auction list route</p> }));
vi.mock('./pages/AuctionRoom', () => ({ AuctionRoom: () => <p>Auction room route</p> }));
vi.mock('./pages/Auth', () => ({ Login: () => <p>Login route</p>, SignUp: () => <p>Sign up route</p> }));
vi.mock('./pages/Sell', () => ({ Sell: () => <p>Sell route</p>, SellSuccess: () => <p>Sell success route</p> }));

describe('App lazy routes', () => {
  let root: Root | undefined;
  let container: HTMLDivElement;

  afterEach(async () => {
    if (root) await act(async () => root?.unmount());
    root = undefined;
    container?.remove();
  });

  it.each([
    ['/subastas', 'Auction list route'],
    ['/subastas/auc-1', 'Auction room route'],
    ['/ingresar', 'Login route'],
    ['/crear-cuenta', 'Sign up route'],
    ['/vender', 'Sell route'],
    ['/vender/publicada/auc-1', 'Sell success route'],
    ['/cuenta', 'Account route'],
    ['/como-funciona', 'How it works route'],
    ['/unknown', 'Not found route'],
  ])('loads %s on demand', async (path, expected) => {
    window.history.replaceState({}, '', path);
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
    await act(async () => root?.render(<App />));
    expect(container.textContent).toContain(expected);
  });
});
