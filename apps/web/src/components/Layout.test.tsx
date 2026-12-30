import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Layout } from './Layout';

vi.mock('../lib/queries', () => ({ useRealtime: vi.fn() }));
vi.mock('../lib/session', () => ({ useSession: () => ({ user: null }) }));
vi.mock('../api', () => ({ isDemo: false }));

type Entry = string | { pathname: string; state: unknown };

describe('Layout', () => {
  let root: Root;
  let container: HTMLDivElement;
  let resize: () => void;
  const disconnect = vi.fn();

  beforeEach(() => {
    vi.stubGlobal('ResizeObserver', class {
      constructor(callback: () => void) {
        resize = callback;
      }
      observe = vi.fn();
      disconnect = disconnect;
    });
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    container.remove();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  async function open(entry: Entry) {
    await act(async () => root.render(
      <MemoryRouter initialEntries={[entry]}>
        <Routes><Route element={<Layout />}><Route path="*" element={<p>Screen</p>} /></Route></Routes>
      </MemoryRouter>,
    ));
  }
  const back = () => container.querySelector<HTMLAnchorElement>('.screen-title .back');

  it.each<[string, Entry, string]>([
    ['the auction that asked to sign in', { pathname: '/ingresar', state: { from: '/subastas/auc-1' } }, '/subastas/auc-1'],
    ['the list, when the screen of origin needs a session', { pathname: '/ingresar', state: { from: '/vender' } }, '/subastas'],
    ['the list, without an origin', '/ingresar', '/subastas'],
    ['the account, from the card (GPW-66)', '/cuenta/tarjeta', '/cuenta'],
    ['sign-in, from sign-up', '/crear-cuenta', '/ingresar'],
  ])('goes back to %s (GPW-232)', async (_, entry, target) => {
    await open(entry);
    expect(back()?.getAttribute('href')).toBe(target);
  });

  it('keeps the auction of origin from sign-up to sign-in', async () => {
    await open({ pathname: '/crear-cuenta', state: { from: '/subastas/auc-1' } });
    await act(async () => back()!.click());
    expect(back()?.getAttribute('href')).toBe('/subastas/auc-1');
  });

  it('gives the real height of the bottom navigation to what is fixed above it (GPW-232)', async () => {
    const height = () => document.documentElement.style.getPropertyValue('--tabbar-height');
    await open('/subastas');
    const tabbar = container.querySelector('.tabbar')!;
    const box = vi.spyOn(tabbar, 'getBoundingClientRect').mockReturnValue({ height: 82 } as DOMRect);
    resize();
    expect(height()).toBe('82px');

    box.mockReturnValue({ height: 0 } as DOMRect); // hidden while the keyboard is open
    resize();
    expect(height()).toBe('82px');

    await act(async () => root.render(null));
    expect(height()).toBe('');
    expect(disconnect).toHaveBeenCalled();
  });

  describe('QA strip (GPW-218)', () => {
    afterEach(() => vi.unstubAllEnvs());
    const strip = () => container.querySelector('.qa-bar')?.textContent;

    it('is above the header in a QA build', async () => {
      vi.stubEnv('VITE_APP_VERSION', '1.2.0-qa.509');
      await open('/subastas');
      expect(strip()).toBe('QA · Entorno de pruebas');
      expect(container.querySelector('.qa-bar')?.nextElementSibling?.className).toBe('navbar');
    });

    it('is not in a PROD build', async () => {
      vi.stubEnv('VITE_APP_VERSION', '1.1.0');
      await open('/subastas');
      expect(strip()).toBeUndefined();
    });
  });

  it('starts a new screen at the top, but not when only the search changes', async () => {
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
    await open('/subastas');
    const search = container.querySelector<HTMLFormElement>('form[role=search]')!;
    search.querySelector('input')!.value = 'guitarra';
    await act(async () => search.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true })));
    expect(scrollTo).not.toHaveBeenCalled();

    await act(async () => container.querySelector<HTMLAnchorElement>('.tabbar a[href="/vender"]')!.click());
    expect(scrollTo).toHaveBeenCalledExactlyOnceWith(0, 0);
  });
});
