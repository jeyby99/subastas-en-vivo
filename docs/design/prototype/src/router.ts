import { useSyncExternalStore } from 'react';

// A tiny hash router: the prototype has five screens and needs no extra dependency.
export type Route =
  | { name: 'login' }
  | { name: 'signup' }
  | { name: 'auctions' }
  | { name: 'auction'; id: number }
  | { name: 'sell' };

export const href = {
  login: '#/login',
  signup: '#/signup',
  auctions: '#/auctions',
  auction: (id: number) => `#/auction/${id}`,
  sell: '#/sell',
};

export function parseHash(hash: string): Route {
  const path = hash.replace(/^#/, '') || '/auctions';
  const auction = path.match(/^\/auction\/(\d+)$/);
  if (auction) return { name: 'auction', id: Number(auction[1]) };
  if (path === '/login') return { name: 'login' };
  if (path === '/signup') return { name: 'signup' };
  if (path === '/sell') return { name: 'sell' };
  return { name: 'auctions' };
}

function subscribe(onChange: () => void) {
  window.addEventListener('hashchange', onChange);
  return () => window.removeEventListener('hashchange', onChange);
}

export function useRoute(): Route {
  const hash = useSyncExternalStore(subscribe, () => window.location.hash);
  return parseHash(hash);
}

export function navigate(to: string) {
  window.location.hash = to;
}
