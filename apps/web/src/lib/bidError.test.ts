import { describe, expect, it } from 'vitest';
import { describeBidError, GENERIC_BID_ERROR } from './bidError';

describe('describeBidError (GPW-76)', () => {
  it('gives the minimum the server sends with BID_TOO_LOW', () => {
    const view = describeBidError({ code: 'BID_TOO_LOW', message: 'Tu puja es menor que la puja mínima.', params: { minimum: 260 } });

    expect(view).toEqual({ text: 'Tu puja es menor que la puja mínima de $260.', minimum: 260 });
  });

  it('falls back to the text of the code when BID_TOO_LOW has no usable minimum', () => {
    const view = describeBidError({ code: 'BID_TOO_LOW', message: 'Tu puja es menor que la puja mínima.', params: { minimum: 'x' } });

    expect(view).toEqual({ text: 'Tu puja es menor que la puja mínima.', minimum: null });
  });

  it('uses the Spanish text of any other contract error as the reason', () => {
    const view = describeBidError({ code: 'AUCTION_CLOSED', message: 'La subasta ya está cerrada.' });

    expect(view).toEqual({ text: 'La subasta ya está cerrada.', minimum: null });
  });

  it.each([
    ['a 5xx without a contract body', new Error('POST /api/auctions/auc-1/bids failed with HTTP 500')],
    ['a network failure', new TypeError('Failed to fetch')],
    ['something that is not an error', 'boom'],
  ])('never shows the details of %s', (_, error) => {
    const view = describeBidError(error);

    expect(view).toEqual({ text: GENERIC_BID_ERROR, minimum: null });
    expect(view.text).not.toMatch(/HTTP|500|\/api|fetch/i);
  });
});
