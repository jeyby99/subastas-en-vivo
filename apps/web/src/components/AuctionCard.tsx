import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import type { Auction } from '../api';
import { categoryOf, formatPrice, formatRemaining } from '../lib/format';
import { auctionResult } from '../lib/result';
import { Icon } from './Icon';

/** Atoms / Badge: the auction state the server decided (GPW-134), the same for every viewer. */
export function StatusBadge({ auction, now }: { auction: Auction; now: number }) {
  const result = auctionResult(auction, now, null);
  return <span className={`badge badge-${result.kind}`}>{result.badge}</span>;
}

export function Countdown({ closesAt, now }: { closesAt: string; now: number }) {
  const remaining = Date.parse(closesAt) - now;
  const urgent = remaining > 0 && remaining <= 10 * 60_000;
  return (
    <span className={urgent ? 'countdown urgent' : 'countdown'}>
      <Icon name="clock" size={14} />
      {remaining > 0 ? `Termina en ${formatRemaining(remaining)}` : 'Cerrada'}
    </span>
  );
}

/**
 * Organisms / Product Thumb: the item photo, or the category gradient and icon from the design system
 * when the item has no photo or it fails to load.
 */
export function ProductThumb({
  auction,
  size = 32,
  eager = false,
}: {
  auction: Pick<Auction, 'category'> & Partial<Pick<Auction, 'imageUrl' | 'title'>>;
  size?: number;
  eager?: boolean;
}) {
  const [failed, setFailed] = useState(false);
  const showPhoto = !!auction.imageUrl && !failed;
  return (
    <div className={`thumb thumb-${auction.category}${showPhoto ? ' has-photo' : ''}`}>
      {showPhoto ? (
        <img
          src={auction.imageUrl!}
          alt={auction.title ?? ''}
          fetchPriority={eager ? 'high' : 'auto'}
          onError={() => setFailed(true)}
        />
      ) : (
        <Icon name={categoryOf(auction.category).icon} size={size} />
      )}
    </div>
  );
}

/** Organisms / Auction Card: "Row" on phones and "Tile" from tablet up (see app.css). */
export function AuctionCard({ auction, now }: { auction: Auction; now: number }) {
  const result = auctionResult(auction, now, null);
  const [flash, setFlash] = useState(false);
  const lastPrice = useRef(auction.currentPrice);

  // Briefly highlights the price when a realtime update changes it.
  useEffect(() => {
    if (auction.currentPrice === lastPrice.current) return;
    lastPrice.current = auction.currentPrice;
    setFlash(true);
    const timer = window.setTimeout(() => setFlash(false), 1200);
    return () => window.clearTimeout(timer);
  }, [auction.currentPrice]);

  return (
    <Link className="card" to={`/subastas/${auction.id}`}>
      <ProductThumb auction={auction} />
      <div className="card-body">
        <div>
          <StatusBadge auction={auction} now={now} />
        </div>
        <h2 className="card-title">{auction.title}</h2>
        <span className="label">{auction.bidCount > 0 ? 'Puja actual' : 'Precio inicial'}</span>
        <div className="card-foot">
          <strong className={flash ? 'price-md flash' : 'price-md'}>{formatPrice(auction.currentPrice)}</strong>
          <Countdown closesAt={auction.closesAt} now={now} />
        </div>
        {result.card && <p className="card-result">{result.card}</p>}
      </div>
    </Link>
  );
}
