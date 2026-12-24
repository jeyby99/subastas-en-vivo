import { useEffect, useState } from 'react';

interface Props {
  title: string;
  startingPrice: number;
  minimumRaise: number;
  durationSeconds: number;
}

const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });

function formatRemaining(seconds: number): string {
  const minutes = Math.floor(seconds / 60);
  return `${minutes}:${String(seconds % 60).padStart(2, '0')}`;
}

/**
 * React island: a demo auction with a countdown and a "place bid" button. It runs only in the
 * browser and talks to no server; the real app validates every bid on the API.
 */
export default function DemoAuction({ title, startingPrice, minimumRaise, durationSeconds }: Props) {
  const [price, setPrice] = useState(startingPrice);
  const [bids, setBids] = useState(0);
  const [remaining, setRemaining] = useState(durationSeconds);
  const closed = remaining === 0;

  useEffect(() => {
    if (closed) return;
    const timer = setInterval(() => setRemaining((seconds) => Math.max(0, seconds - 1)), 1000);
    return () => clearInterval(timer);
  }, [closed]);

  function placeBid() {
    setPrice((current) => (bids === 0 ? current : current + minimumRaise));
    setBids((count) => count + 1);
  }

  function restart() {
    setPrice(startingPrice);
    setBids(0);
    setRemaining(durationSeconds);
  }

  const nextBid = bids === 0 ? price : price + minimumRaise;

  return (
    <div className="demo-auction">
      <p className="demo-label">Demo: nothing is charged</p>
      <h3>{title}</h3>
      <p className="demo-price" aria-live="polite">
        {closed && bids === 0 ? (
          'Closed without bids'
        ) : (
          <>
            {closed ? 'Sold for' : 'Current price'} <strong>{usd.format(price)}</strong>
            {' · '}
            {bids} {bids === 1 ? 'bid' : 'bids'}
          </>
        )}
      </p>
      <p className="demo-clock">
        {closed ? 'Closed' : <>Ends in <time>{formatRemaining(remaining)}</time></>}
      </p>
      {closed ? (
        <button type="button" onClick={restart}>
          Start again
        </button>
      ) : (
        <button type="button" onClick={placeBid}>
          Place bid {usd.format(nextBid)}
        </button>
      )}
    </div>
  );
}
