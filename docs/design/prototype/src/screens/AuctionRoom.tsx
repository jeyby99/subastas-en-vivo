import { useEffect, useRef, useState, type FormEvent } from 'react';
import { MIN_INCREMENT, findAuction, formatTimeLeft, type Bid } from '../data';
import { href } from '../router';

// The four states of a bid, as defined for the auction room in the proposal.
type BidState =
  | { kind: 'idle' }
  | { kind: 'pending'; amount: number }
  | { kind: 'accepted'; amount: number }
  | { kind: 'outbid'; by: number }
  | { kind: 'closed'; won: boolean; price: number };

export function AuctionRoom({ id }: { id: number }) {
  const auction = findAuction(id);
  const [price, setPrice] = useState(auction?.currentPrice ?? 0);
  const [history, setHistory] = useState<Bid[]>(auction?.history ?? []);
  const [amount, setAmount] = useState(price + MIN_INCREMENT);
  const [state, setState] = useState<BidState>({ kind: 'idle' });
  const timer = useRef<number | undefined>(undefined);

  useEffect(() => () => window.clearTimeout(timer.current), []);

  if (!auction) {
    return (
      <section>
        <p>Esta subasta no existe.</p>
        <a href={href.auctions}>Volver a las subastas</a>
      </section>
    );
  }

  const minimum = price + MIN_INCREMENT;
  const closed = state.kind === 'closed';
  const tooLow = amount < minimum;

  const placeBid = (event: FormEvent) => {
    event.preventDefault();
    if (tooLow || closed) return;
    setState({ kind: 'pending', amount });
    // Simulates the server confirming the bid after a short delay.
    timer.current = window.setTimeout(() => {
      setPrice(amount);
      setHistory((previous) => [{ bidder: 'Tú', amount, minutesAgo: 0 }, ...previous]);
      setAmount(amount + MIN_INCREMENT);
      setState({ kind: 'accepted', amount });
    }, 900);
  };

  // Prototype-only controls, so reviewers can see every state of the bid panel.
  const simulateOutbid = () => {
    const by = price + MIN_INCREMENT;
    setPrice(by);
    setHistory((previous) => [{ bidder: 'Otro usuario', amount: by, minutesAgo: 0 }, ...previous]);
    setAmount(by + MIN_INCREMENT);
    setState({ kind: 'outbid', by });
  };
  const simulateClose = () => {
    const won = history[0]?.bidder === 'Tú';
    setState({ kind: 'closed', won, price });
  };

  return (
    <section className="room">
      <a className="back" href={href.auctions}>
        ← Subastas
      </a>

      <div className="room-media">
        <div className="thumb large" aria-hidden="true" />
        <div className="room-info">
          <h1>{auction.title}</h1>
          <p className="muted">
            Vende {auction.seller} · {auction.condition}
          </p>
          <p>{auction.description}</p>
        </div>
      </div>

      <aside className="bid-panel" aria-live="polite">
        <div className="bid-panel-head">
          <div>
            <p className="label">Precio actual</p>
            <p className="price big">${price}</p>
          </div>
          <p className={auction.endsInMinutes <= 10 && !closed ? 'timer urgent' : 'timer'}>
            {closed ? 'Cerrada' : formatTimeLeft(auction.endsInMinutes)}
          </p>
        </div>

        <BidStatus state={state} />

        {!closed && (
          <form className="bid-form" onSubmit={placeBid}>
            <label>
              Tu puja (mínimo ${minimum})
              <input
                type="number"
                inputMode="numeric"
                min={minimum}
                step={1}
                value={amount}
                onChange={(event) => setAmount(Number(event.target.value))}
                aria-invalid={tooLow}
              />
            </label>
            {tooLow && <p className="error small">La puja mínima es ${minimum}.</p>}
            <button className="btn primary" type="submit" disabled={state.kind === 'pending'}>
              {state.kind === 'pending' ? 'Enviando…' : `Pujar $${amount}`}
            </button>
          </form>
        )}

        <h2 className="history-title">Historial de pujas</h2>
        <ol className="history">
          {history.map((bid, index) => (
            <li key={`${bid.bidder}-${bid.amount}-${index}`}>
              <span>{bid.bidder}</span>
              <strong>${bid.amount}</strong>
              <span className="muted small">{bid.minutesAgo === 0 ? 'ahora' : `hace ${bid.minutesAgo} min`}</span>
            </li>
          ))}
        </ol>

        <details className="proto-controls">
          <summary>Controles del prototipo</summary>
          <p className="muted small">Solo para la revisión del diseño: simulan lo que haría el servidor.</p>
          <div className="row">
            <button className="btn" type="button" onClick={simulateOutbid} disabled={closed}>
              Simular que te superan
            </button>
            <button className="btn" type="button" onClick={simulateClose} disabled={closed}>
              Cerrar la subasta
            </button>
          </div>
        </details>
      </aside>
    </section>
  );
}

function BidStatus({ state }: { state: BidState }) {
  switch (state.kind) {
    case 'idle':
      return null;
    case 'pending':
      return <p className="status pending">Enviando tu puja de ${state.amount}…</p>;
    case 'accepted':
      return <p className="status accepted">Tu puja de ${state.amount} es la más alta.</p>;
    case 'outbid':
      return <p className="status outbid">Te superaron con ${state.by}. Puja de nuevo para recuperar el primer lugar.</p>;
    case 'closed':
      return state.won ? (
        <p className="status accepted">
          ¡Ganaste! Cobramos ${state.price} a tu tarjeta registrada.
        </p>
      ) : (
        <p className="status closed">Subasta cerrada. El precio final fue ${state.price}.</p>
      );
  }
}
