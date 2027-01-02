/**
 * The purchases whose charge was declined (GPW-206, docs/specs/GPW-206-declined-payment-screens.md).
 * The API decides the deadline, the block to bid and the result of each charge. This only shows them.
 */
import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { api, type Auction, type PendingPayment } from '../api';
import { formatPrice } from './format';
import { CLOSING_RETRIES_MS, keys } from './queries';
import { useSession } from './session';

const NONE: PendingPayment[] = [];

/** How often, and how many times, a charge in progress is asked again. */
export const CHECK_EVERY_MS = 2_000;
export const CHECKS = 10;

/** The ones that a new card pays. The rest are already being charged. */
export const toPay = (owed: PendingPayment[]) => owed.filter((purchase) => purchase.paymentStatus === 'FAILED');

/** Added in cents: 0.1 + 0.2 is 0.30000000000000004 in binary. */
export const totalOf = (purchases: Array<Pick<PendingPayment, 'amount'>>) =>
  purchases.reduce((cents, { amount }) => cents + Math.round(amount * 100), 0) / 100;

const DEADLINE = new Intl.DateTimeFormat('es-EC', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

/** "mar 29 dic, 19:05", in the time of the device. */
export function formatDeadline(iso: string): string {
  const parts = Object.fromEntries(DEADLINE.formatToParts(new Date(iso)).map(({ type, value }) => [type, value.replace('.', '')]));
  return `${parts.weekday} ${parts.day} ${parts.month}, ${parts.hour}:${parts.minute}`;
}

/** Why the user cannot bid in any auction. */
export function blockedText(owed: PendingPayment[]): string {
  const [first] = owed;
  if (!first) return '';
  const what =
    owed.length === 1 ? `tu pago de ${formatPrice(first.amount)} por «${first.title}»` : `tus ${owed.length} pagos por ${formatPrice(totalOf(owed))}`;
  if (toPay(owed).length === 0) return `Todavía no puedes pujar: estamos cobrando ${what}.`;
  return `Todavía no puedes pujar: ${what} ${owed.length === 1 ? 'está pendiente' : 'están pendientes'}.`;
}

/** What happened with one purchase after Stripe accepted the new card. */
export type ChargeState = 'charging' | 'paid' | 'declined' | 'too-late';

/**
 * `versionBefore` is the version of the declined auction when the card was sent. Until the signed event of
 * Stripe arrives, the auction still says FAILED for the old card: only a newer version is a new answer.
 */
export function chargeState(auction: Auction | undefined, versionBefore: number | undefined): ChargeState {
  if (!auction) return 'charging';
  if (auction.outcome === 'SOLD') return 'paid';
  if (auction.outcome === 'CLOSED_WITHOUT_SALE') return 'too-late';
  const answered = versionBefore !== undefined && auction.version > versionBefore;
  return auction.paymentStatus === 'FAILED' && answered ? 'declined' : 'charging';
}

/**
 * What the signed-in user owes, kept fresh while the screen is open: it is read again when the screen
 * opens, with each event of those auctions, while a charge is in progress, and when the nearest deadline passes.
 */
export function usePendingPayments(): PendingPayment[] {
  const { user, token } = useSession();
  const client = useQueryClient();
  const owed = user?.pendingPayments ?? NONE;
  const userId = user?.id;

  useEffect(() => {
    if (token && userId) void client.invalidateQueries({ queryKey: keys.me(token) });
  }, [client, token, userId]);

  const ids = owed.map((purchase) => purchase.auctionId).join(' ');
  useEffect(() => {
    if (!token || !ids) return undefined;
    const reload = () => void client.invalidateQueries({ queryKey: keys.me(token) });
    const stops = ids.split(' ').map((id) => api.watchAuction(id, reload));
    return () => stops.forEach((stop) => stop());
  }, [client, ids, token]);

  // The event can arrive before the new data can be read (between two tabs of the prototype), or not at all:
  // without this, the screen would say "in progress" for a charge that already ended, with no way to go on.
  const charging = owed.filter((purchase) => purchase.paymentStatus === 'PENDING').map((purchase) => purchase.auctionId).join(' ');
  useEffect(() => {
    if (!token || !charging) return undefined;
    let checks = 0;
    const timer = window.setInterval(() => {
      checks += 1;
      if (checks === CHECKS) window.clearInterval(timer);
      void client.invalidateQueries({ queryKey: keys.me(token) });
    }, CHECK_EVERY_MS);
    return () => window.clearInterval(timer);
  }, [charging, client, token]);

  // The API closes the auction and says it with an event. This is for the event that does not arrive.
  const deadline = owed[0]?.deadline;
  useEffect(() => {
    if (!token || !deadline) return undefined;
    const left = Math.max(0, Date.parse(deadline) - Date.now());
    const timers = CLOSING_RETRIES_MS.map((after) =>
      window.setTimeout(() => {
        void client.invalidateQueries({ queryKey: keys.me(token) });
        void client.invalidateQueries({ queryKey: keys.auctions });
      }, left + after),
    );
    return () => timers.forEach((timer) => window.clearTimeout(timer));
  }, [client, deadline, token]);

  return owed;
}
