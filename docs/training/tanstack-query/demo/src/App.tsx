import { useState } from 'react';
import { serverStats } from './fakeApi';
import { useAuction, useAuctions, usePlaceBid } from './queries';

export function App() {
  const [selectedId, setSelectedId] = useState<number | null>(null);

  return (
    <main className="page">
      <h1>TanStack Query demo</h1>
      <p className="muted">
        Server state for the Live Auctions room (GPW-13). Another bidder raises a random auction every 6 seconds on the
        fake server; the list polls every 4 seconds and shows the change.
      </p>
      <div className="grid">
        <AuctionList selectedId={selectedId} onSelect={setSelectedId} />
        {selectedId === null ? (
          <section className="card muted">Choose an auction to open its room.</section>
        ) : (
          <AuctionRoom key={selectedId} id={selectedId} />
        )}
      </div>
    </main>
  );
}

function AuctionList({ selectedId, onSelect }: { selectedId: number | null; onSelect: (id: number) => void }) {
  const { data, isPending, isError, error, isFetching } = useAuctions();

  if (isPending) return <section className="card">Loading auctions…</section>;
  if (isError) return <section className="card error">Could not load auctions: {error.message}</section>;

  return (
    <section className="card">
      <h2>
        Auctions <span className="badge">{isFetching ? 'refreshing…' : 'up to date'}</span>
      </h2>
      <ul className="list">
        {data.map((auction) => (
          <li key={auction.id}>
            <button
              className={auction.id === selectedId ? 'row selected' : 'row'}
              onClick={() => onSelect(auction.id)}
            >
              <span>{auction.title}</span>
              <strong>${auction.currentPrice}</strong>
            </button>
          </li>
        ))}
      </ul>
      <p className="muted small">Requests the fake server has received: {serverStats.requests}</p>
    </section>
  );
}

function AuctionRoom({ id }: { id: number }) {
  const { data: auction, isPending, isFetching } = useAuction(id);
  const placeBid = usePlaceBid(id);

  if (isPending) return <section className="card">Opening the room…</section>;
  if (!auction) return null;

  const nextBid = auction.currentPrice + 5;

  return (
    <section className="card">
      <h2>{auction.title}</h2>
      <p>
        Current price <strong>${auction.currentPrice}</strong> · {auction.bids} bids
        {isFetching && <span className="badge">refreshing…</span>}
      </p>
      <button className="cta" disabled={placeBid.isPending} onClick={() => placeBid.mutate(nextBid)}>
        {placeBid.isPending ? 'Sending…' : `Bid $${nextBid}`}
      </button>
      {placeBid.isError && <p className="error">{placeBid.error.message}</p>}
      {placeBid.isSuccess && <p className="ok">Bid accepted at ${placeBid.data.currentPrice}.</p>}
      <p className="muted small">
        Open another auction and come back: this one shows at once from the cache, then refreshes in the background.
      </p>
    </section>
  );
}
