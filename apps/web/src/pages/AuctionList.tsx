import { Link, useSearchParams } from 'react-router';
import type { Category } from '../api';
import { AuctionCard } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { RetryButton } from '../components/RetryButton';
import { useOnline } from '../lib/connection';
import { acceptsBids, categories, displayStatus } from '../lib/format';
import { loadErrorText } from '../lib/loadError';
import { isStoredCopy, keys, useAuctions, useClosingFallback, useNow } from '../lib/queries';

export function AuctionList() {
  const list = useAuctions();
  const { data: auctions, isPending, isError, error, errorUpdatedAt, refetch } = list;
  const online = useOnline();
  // `online` alone is not enough: outside a room nothing tells that the API does not answer (GPW-231).
  const outdated = !!auctions && (!online || isError || list.isPaused || list.failureCount > 0);
  const stored = isStoredCopy(list);
  const [params, setParams] = useSearchParams();
  const now = useNow();
  useClosingFallback(auctions, now, keys.auctions);
  const category = (params.get('categoria') as Category | null) ?? null;
  const query = (params.get('q') ?? '').trim().toLocaleLowerCase('es');

  const setCategory = (value: Category | null) => {
    const next = new URLSearchParams(params);
    if (value) next.set('categoria', value);
    else next.delete('categoria');
    setParams(next, { replace: true });
  };

  const live = (auctions ?? []).filter((auction) => acceptsBids(displayStatus(auction, now)));
  const visible = live
    .filter((auction) => !category || auction.category === category)
    .filter((auction) => !query || auction.title.toLocaleLowerCase('es').includes(query))
    .sort((a, b) => Date.parse(a.closesAt) - Date.parse(b.closesAt));
  // Closing auctions join the closed ones: they no longer take bids and wait for the server's result.
  const closed = (auctions ?? []).filter((auction) => !acceptsBids(displayStatus(auction, now)));
  const searching = !!category || !!query;

  return (
    <>
      <section className="hero">
        <div>
          <h1>Puja en vivo, gana limpio.</h1>
          <p>Todos ven cada puja al instante y el servidor cierra cada subasta justo a tiempo.</p>
        </div>
        <Link className="btn btn-gold" to="/como-funciona">
          Cómo funciona
        </Link>
      </section>

      <div className="list-head">
        <h1>En vivo ahora</h1>
        <p className="muted">
          {stored
            ? `Esta es la última lista que viste.${outdated ? '' : ' La estamos actualizando.'}`
            : auctions
              ? `${live.length} ${live.length === 1 ? 'subasta recibe' : 'subastas reciben'} pujas en este momento.`
              : // Without an answer there is no number: 0 would say that nobody is selling.
                'Aquí verás las subastas que reciben pujas.'}
        </p>
      </div>

      {outdated && (
        <div className="toast error" role="status">
          <Icon name="info" />
          <span>
            {online ? 'No pudimos actualizar las subastas.' : 'Sin conexión.'} Los precios pueden haber cambiado y no
            puedes pujar hasta que se actualicen.
          </span>
          {online && !list.isFetching && (
            <RetryButton small error={error} failedAt={errorUpdatedAt} onRetry={() => void refetch()} />
          )}
        </div>
      )}

      <div className="chips" role="group" aria-label="Categorías">
        <button className="chip" type="button" aria-pressed={!category} onClick={() => setCategory(null)}>
          Todas
        </button>
        {categories.map((item) => (
          <button
            key={item.value}
            className="chip"
            type="button"
            aria-pressed={category === item.value}
            onClick={() => setCategory(item.value)}
          >
            {item.label}
          </button>
        ))}
      </div>

      {isPending && <p className="muted page-loading">Cargando subastas…</p>}
      {isError && !auctions && (
        <div className="empty">
          <p role="alert">{loadErrorText(error, 'No pudimos cargar las subastas.')}</p>
          <RetryButton error={error} failedAt={errorUpdatedAt} onRetry={() => void refetch()} />
        </div>
      )}
      {auctions && visible.length === 0 && (
        <div className="empty no-results">
          <div className="phone-only">
            <Icon name="search" size={32} />
          </div>
          {/* Tailwind with our tokens (GPW-160). It looks as before: app.css has no rule for these three on this element. */}
          <p className="bg-surface text-ink md:px-4">
            {searching ? 'No hay subastas que coincidan con tu búsqueda.' : 'Ahora no hay subastas abiertas.'}
          </p>
          <div className="phone-only">
            <p>{searching ? 'Prueba con otra palabra o mira todas las subastas.' : 'Las nuevas aparecen aquí. También puedes publicar la tuya.'}</p>
            <Link className="btn btn-secondary btn-block" to={searching ? '/subastas' : '/vender'}>
              {searching ? 'Ver todas las subastas' : 'Vender un artículo'}
            </Link>
          </div>
        </div>
      )}

      <ul className="auction-list">
        {visible.map((auction) => (
          <li key={auction.id}>
            <AuctionCard auction={auction} now={now} />
          </li>
        ))}
      </ul>

      {closed.length > 0 && (
        <section style={{ marginTop: 40 }}>
          <h2>Cerradas recientemente</h2>
          <ul className="auction-list">
            {closed.map((auction) => (
              <li key={auction.id}>
                <AuctionCard auction={auction} now={now} />
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}
