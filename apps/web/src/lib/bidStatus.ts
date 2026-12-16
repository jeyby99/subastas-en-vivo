// Status of the buyer's bid as the bid panel shows it (GPW-77).
import { formatPrice } from './format';

/** pending: sent, no answer yet. accepted: the buyer leads. outbid: someone else leads. closed: the auction ended. */
export type BidStatusKind = 'pending' | 'accepted' | 'outbid' | 'closed';

export interface BidStatusView {
  status: BidStatusKind;
  /** CSS class of `.bid-status`; each status has its own color. */
  className: string;
  text: string;
}

export interface BidStatusInput {
  /** The result of a closed auction (from auctionResult), or null while it accepts bids. */
  closed: { tone: string; panel: string } | null;
  sending: boolean;
  leading: boolean;
  hasBid: boolean;
  currentPrice: number;
}

/** Returns what the panel shows, or null when the buyer has nothing to see yet (no bid, auction open). */
export function bidStatusView({ closed, sending, leading, hasBid, currentPrice }: BidStatusInput): BidStatusView | null {
  if (closed) return { status: 'closed', className: closed.tone, text: closed.panel };
  if (sending) return { status: 'pending', className: 'pending', text: 'Enviando tu puja…' };
  const price = formatPrice(currentPrice);
  if (leading) return { status: 'accepted', className: 'leading', text: `Vas ganando con ${price}.` };
  if (hasBid) return { status: 'outbid', className: 'outbid', text: `Te superaron con ${price}. Vuelve a pujar.` };
  return null;
}
