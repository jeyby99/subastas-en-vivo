import { useState } from 'react';

interface Auction {
  id: string;
  title: string;
  category: string;
  startingPrice: number;
  photo: string;
}

const LABELS: Record<string, string> = { CAMERAS: 'Cameras', MUSIC: 'Music', BIKES: 'Bikes', HOME: 'Home' };
const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' });

/** React island: filters by category the auctions that Astro read at build time. */
export default function AuctionExplorer({ auctions }: { auctions: Auction[] }) {
  const [selected, setSelected] = useState<string | null>(null);
  const categories = [...new Set(auctions.map(({ category }) => category))];
  const visible = auctions.filter(({ category }) => selected === null || category === selected);

  return (
    <>
      <div className="auction-filters" role="group" aria-label="Filter auctions by category">
        {[null, ...categories].map((category) => (
          <button
            key={category ?? 'all'}
            type="button"
            aria-pressed={selected === category}
            onClick={() => setSelected(category)}
          >
            {category === null ? 'All' : (LABELS[category] ?? category)}
          </button>
        ))}
      </div>
      <ul className="auction-list">
        {visible.map(({ id, title, startingPrice, photo }) => (
          <li key={id}>
            <img src={photo} alt={`Photo of the item: ${title}`} width={600} height={450} loading="lazy" />
            <h3>{title}</h3>
            <p>Starting price {usd.format(startingPrice)}</p>
          </li>
        ))}
      </ul>
    </>
  );
}
