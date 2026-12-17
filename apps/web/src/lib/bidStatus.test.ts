import { describe, expect, it } from 'vitest';
import { bidStatusView, type BidStatusInput } from './bidStatus';

const open: BidStatusInput = { closed: null, sending: false, leading: false, hasBid: true, currentPrice: 250 };

describe('bidStatusView (GPW-77)', () => {
  it('gives each status its own class and text', () => {
    const views = [
      bidStatusView({ ...open, sending: true }),
      bidStatusView({ ...open, leading: true }),
      bidStatusView(open),
      bidStatusView({ ...open, closed: { tone: 'closed', panel: 'Ganó Ana con $250' } }),
    ];

    expect(views.map((view) => view?.status)).toEqual(['pending', 'accepted', 'outbid', 'closed']);
    expect(new Set(views.map((view) => view?.className)).size).toBe(4);
    expect(new Set(views.map((view) => view?.text)).size).toBe(4);
  });

  it('tells the leader and the outbid buyer the current price', () => {
    expect(bidStatusView({ ...open, leading: true })?.text).toBe('Vas ganando con $250.');
    expect(bidStatusView(open)?.text).toBe('Te superaron con $250. Vuelve a pujar.');
  });

  it('shows the closed result over any other status', () => {
    const view = bidStatusView({ ...open, sending: true, leading: true, closed: { tone: 'won', panel: '¡Ganaste! Pago pendiente de $250' } });

    expect(view).toEqual({ status: 'closed', className: 'won', text: '¡Ganaste! Pago pendiente de $250' });
  });

  it('shows nothing while the buyer has no bid in an open auction', () => {
    expect(bidStatusView({ ...open, hasBid: false })).toBeNull();
  });
});
