import { describe, expect, it } from 'vitest';
import type { Auction, PendingPayment } from '../api';
import { blockedText, chargeState, formatDeadline, toPay, totalOf } from './pendingPayments';

const owe = (amount: number, paymentStatus: PendingPayment['paymentStatus'] = 'FAILED'): PendingPayment => ({
  auctionId: `auc-${amount}`, title: `Item ${amount}`, amount, deadline: '2026-12-29T19:05:00', paymentStatus,
});
const auction = (fields: Partial<Auction>) => ({ outcome: 'PENDING', paymentStatus: 'FAILED', version: 7, ...fields }) as Auction;

describe('what is owed', () => {
  it('adds only the declined purchases, in cents', () => {
    expect(totalOf([owe(0.1), owe(0.2)])).toBe(0.3);
    expect(totalOf(toPay([owe(115), owe(150, 'PENDING')]))).toBe(115);
  });

  it('writes the deadline in 24 hours', () => {
    expect(formatDeadline('2026-12-29T19:05:00')).toBe('mar 29 dic, 19:05');
    expect(formatDeadline('2026-12-30T00:05:00')).toContain(', 00:05');
  });

  it('says why the user cannot bid', () => {
    expect(blockedText([])).toBe('');
    expect(blockedText([owe(150)])).toBe('Todavía no puedes pujar: tu pago de $150 por «Item 150» está pendiente.');
    expect(blockedText([owe(115), owe(150, 'PENDING')])).toBe('Todavía no puedes pujar: tus 2 pagos por $265 están pendientes.');
    expect(blockedText([owe(150, 'PENDING')])).toBe('Todavía no puedes pujar: estamos cobrando tu pago de $150 por «Item 150».');
  });
});

describe('chargeState', () => {
  it.each([
    ['the old answer, before the event of Stripe', auction({}), 7, 'charging'],
    ['the new charge in progress', auction({ paymentStatus: 'PENDING', version: 8 }), 7, 'charging'],
    ['declined again', auction({ version: 9 }), 7, 'declined'],
    ['paid', auction({ outcome: 'SOLD', paymentStatus: 'SUCCEEDED', version: 9 }), 7, 'paid'],
    ['the time ended', auction({ outcome: 'CLOSED_WITHOUT_SALE' }), 7, 'too-late'],
    ['an unknown version before', auction({}), undefined, 'charging'],
    ['an auction that has not loaded', undefined, 7, 'charging'],
  ])('%s', (_name, given, before, expected) => {
    expect(chargeState(given, before)).toBe(expected);
  });
});
