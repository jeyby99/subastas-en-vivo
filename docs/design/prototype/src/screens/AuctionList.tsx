import { useState } from 'react';
import { auctions, categories, formatTimeLeft } from '../data';
import { href } from '../router';

export function AuctionList() {
  const [category, setCategory] = useState('Todas');
  const [query, setQuery] = useState('');

  const visible = auctions.filter(
    (auction) =>
      (category === 'Todas' || auction.category === category) &&
      auction.title.toLowerCase().includes(query.trim().toLowerCase()),
  );

  return (
    <section className="list-page">
      <div className="list-head">
        <h1>Subastas activas</h1>
        <input
          className="search"
          type="search"
          placeholder="Buscar productos"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>

      <div className="chips" role="group" aria-label="Categorías">
        {categories.map((name) => (
          <button
            key={name}
            className="chip"
            aria-pressed={category === name}
            onClick={() => setCategory(name)}
          >
            {name}
          </button>
        ))}
      </div>

      {visible.length === 0 ? (
        <p className="muted">No hay subastas que coincidan con tu búsqueda.</p>
      ) : (
        <ul className="grid">
          {visible.map((auction) => (
            <li key={auction.id}>
              <a className="auction-card" href={href.auction(auction.id)}>
                <div className="thumb" aria-hidden="true" />
                <div className="auction-card-body">
                  <h2>{auction.title}</h2>
                  <p className="price">${auction.currentPrice}</p>
                  <p className="meta">
                    <span className={auction.endsInMinutes <= 10 ? 'urgent' : undefined}>
                      {formatTimeLeft(auction.endsInMinutes)}
                    </span>
                    <span>{auction.history.length} pujas</span>
                  </p>
                </div>
              </a>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
