import type { Auction, Category } from '../api';
import type { IconName } from '../components/Icon';
import { randomId } from './webCrypto';

const usd = new Intl.NumberFormat('es-EC', {
  style: 'currency',
  currency: 'USD',
  minimumFractionDigits: 0,
  maximumFractionDigits: 2,
});

export const formatPrice = (amount: number) => usd.format(amount).replace('US$', '$').replace(/\s/g, '');

export const categories: Array<{ value: Category; label: string; icon: IconName }> = [
  { value: 'CAMERAS', label: 'Cámaras', icon: 'camera' },
  { value: 'MUSIC', label: 'Música', icon: 'music' },
  { value: 'BIKES', label: 'Bicis', icon: 'bike' },
  { value: 'HOME', label: 'Hogar', icon: 'coffee' },
];

export const categoryOf = (value: Category) => categories.find((category) => category.value === value)!;

export const ENDING_SOON_MS = 10 * 60_000;

/** "04:59" under an hour, "1 h 40 min" under a day, "6 d 2 h" beyond. */
export function formatRemaining(ms: number): string {
  if (ms <= 0) return 'Cerrada';
  const totalSeconds = Math.floor(ms / 1000);
  const days = Math.floor(totalSeconds / 86_400);
  const hours = Math.floor((totalSeconds % 86_400) / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (days > 0) return `${days} d ${hours} h`;
  if (hours > 0) return `${hours} h ${minutes} min`;
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

export function formatAgo(iso: string, now: number): string {
  const minutes = Math.floor((now - Date.parse(iso)) / 60_000);
  if (minutes < 1) return 'ahora';
  if (minutes < 60) return `hace ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  return `hace ${hours} h`;
}

export type DisplayStatus = 'live' | 'ending' | 'closed';

export function displayStatus(auction: Auction, now: number): DisplayStatus {
  const remaining = Date.parse(auction.closesAt) - now;
  if (auction.status === 'CLOSED' || remaining <= 0) return 'closed';
  return remaining <= ENDING_SOON_MS ? 'ending' : 'live';
}

export function initials(name: string): string {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]!.toUpperCase())
    .join('');
}

export function newIdempotencyKey(): string {
  return randomId();
}
