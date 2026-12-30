import { useQueries, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import { api, isDemo, type Auction } from '../api';
import { ProductThumb } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { OwedNotice } from '../components/PaymentNotice';
import { formatPrice, initials } from '../lib/format';
import { auctionResult } from '../lib/result';
import { isStoredCopy, keys, useAuctions, useClosingFallback, useNow } from '../lib/queries';
import { usePendingPayments } from '../lib/pendingPayments';
import { useSession } from '../lib/session';

function LoadError({ text, onRetry }: { text: string; onRetry: () => void }) {
  return (
    <div className="empty" role="alert">
      <p>{text}</p>
      <button className="btn btn-secondary" type="button" onClick={onRetry}>
        Reintentar
      </button>
    </div>
  );
}

/** One auction: a line of text from tablet up; on phones a row with the photo and the status apart (GPW-232). */
function AuctionRow({ auction, line, detail, status }: { auction: Auction; line: string; detail: string; status: string }) {
  return (
    <li>
      <Link to={`/subastas/${auction.id}`}>
        <div className="row-photo phone-only">
          <ProductThumb auction={{ category: auction.category, imageUrl: auction.imageUrl }} size={20} />
        </div>
        <div className="row-text">
          <span>{auction.title}</span>
          <span className="row-detail phone-only">{detail}</span>
        </div>
        <span className="wide-only">{line}</span>
        <span className={`row-status phone-only ${STATUS_TONES[status] ?? ''}`}>{status}</span>
      </Link>
    </li>
  );
}

const STATUS_TONES: Record<string, string> = { 'Vas ganando': 'good', Ganada: 'good', 'Te superaron': 'bad', 'Pago pendiente': 'bad' };

export function Account() {
  const { user, ready, logout, refresh } = useSession();
  const owed = usePendingPayments();
  // Stripe can confirm the card after the person left its screen (GPW-66).
  const cardPending = user?.cardVerified === false;
  useEffect(() => {
    if (cardPending) refresh().catch(() => undefined); // the account shows what it already knew
  }, [cardPending, refresh]);
  const list = useAuctions();
  const { isError, refetch } = list;
  // The stored copy does not say who sells or who leads: with it, a winning buyer would read "Te superaron" (GPW-231).
  const data = isStoredCopy(list) ? undefined : list.data;
  const isPending = !data && !isError;
  const auctions = data ?? [];
  const client = useQueryClient();
  const navigate = useNavigate();
  const now = useNow();
  // This page watches no auction over STOMP, so it asks the server again for those stuck in "closing".
  useClosingFallback(auctions, now, keys.auctions);
  const histories = useQueries({
    queries: auctions.map((auction) => ({ queryKey: keys.bids(auction.id), queryFn: () => api.bidHistory(auction.id) })),
  });

  if (ready && !user) return <Navigate to="/ingresar" state={{ from: '/cuenta' }} replace />;
  if (!user) return null;

  // A failed reload keeps the last data, so an error is shown only for what never loaded.
  const failedHistories = histories.filter((history) => history.isError && !history.data);
  const loadingHistories = isPending || histories.some((history) => history.isPending);

  const mine = auctions.filter((auction) => auction.sellerId === user.id);
  const biddedOn = auctions.filter((_, index) => histories[index]?.data?.some((bid) => bid.bidderId === user.id));

  // Once closing, the status comes from the server result (GPW-134), not from the leader and the clock.
  const statusText = (auction: (typeof auctions)[number]) =>
    auctionResult(auction, now, user.id).account ?? (auction.leaderId === user.id ? 'Vas ganando' : 'Te superaron');

  const reset = async () => {
    await api.resetDemo();
    await client.invalidateQueries();
    navigate('/subastas');
  };

  return (
    <section className="account">
      <div className="account-head">
        <span className="avatar">{initials(user.displayName)}</span>
        <div>
          <h1>{user.displayName}</h1>
          <p className="muted">
            {user.email} · {user.city}
            <span className="wide-only"> · </span>
            <span className={user.cardVerified ? 'account-card verified' : 'account-card'}>
              Tarjeta {user.cardVerified ? 'verificada' : 'pendiente'}
            </span>
          </p>
          <Link className="account-card-link" to="/cuenta/tarjeta">
            {user.cardVerified ? 'Cambiar tarjeta' : 'Registrar tarjeta'}
          </Link>
        </div>
      </div>

      {owed.length > 0 && <OwedNotice owed={owed} />}

      {isError && !data ? (
        <LoadError text="No pudimos cargar tus pujas ni tus subastas." onRetry={() => void refetch()} />
      ) : (
        <>
          <div>
            <h2>Mis pujas</h2>
            {failedHistories.length > 0 && (
              <LoadError text="No pudimos cargar todas tus pujas." onRetry={() => failedHistories.forEach((history) => void history.refetch())} />
            )}
            {biddedOn.length === 0 ? (
              failedHistories.length === 0 && (
                <>
                  <p className="muted">{loadingHistories ? 'Cargando tus pujas…' : 'Todavía no has pujado.'}</p>
                  {!loadingHistories && (
                    <Link className="btn btn-primary btn-block phone-only" to="/subastas">
                      Ver subastas
                    </Link>
                  )}
                </>
              )
            ) : (
              <ul className="rows">
                {biddedOn.map((auction) => (
                  <AuctionRow
                    key={auction.id}
                    auction={auction}
                    line={`${formatPrice(auction.currentPrice)} · ${statusText(auction)}`}
                    detail={formatPrice(auction.currentPrice)}
                    status={statusText(auction)}
                  />
                ))}
              </ul>
            )}
          </div>

          <div>
            <h2>Mis subastas</h2>
            {isPending ? (
              <p className="muted">Cargando tus subastas…</p>
            ) : mine.length === 0 ? (
              <>
                <p className="muted">
                  No has publicado artículos.{' '}
                  <Link className="wide-only" to="/vender">
                    Vender un artículo
                  </Link>
                </p>
                <Link className="btn btn-secondary btn-block phone-only" to="/vender">
                  Vender un artículo
                </Link>
              </>
            ) : (
              <ul className="rows">
                {mine.map((auction) => {
                  const result = auctionResult(auction, now, user.id);
                  const price = formatPrice(auction.finalPrice ?? auction.currentPrice);
                  return (
                    <AuctionRow
                      key={auction.id}
                      auction={auction}
                      line={result.card ?? `${formatPrice(auction.currentPrice)} · ${auction.bidCount} pujas`}
                      detail={`${price} · ${auction.bidCount} ${auction.bidCount === 1 ? 'puja' : 'pujas'}`}
                      status={result.badge}
                    />
                  );
                })}
              </ul>
            )}
          </div>
        </>
      )}

      <div className="account-actions">
        <button className="btn btn-secondary" type="button" onClick={logout}>
          Cerrar sesión
        </button>
        {isDemo && (
          <button className="btn btn-ghost" type="button" onClick={() => void reset()}>
            <Icon name="clock" /> Reiniciar datos de demostración
          </button>
        )}
      </div>
    </section>
  );
}

export function HowItWorks() {
  return (
    <section className="how">
      <h1>Cómo funciona</h1>
      <p className="muted">Subastas en vivo permite comprar y vender en subastas cortas desde el celular, la tablet o la computadora.</p>
      <ol className="steps">
        <li>
          <div>
            <strong>Crea tu cuenta y registra una tarjeta.</strong>
            <p className="muted">Solo puja quien tiene una tarjeta verificada. No se cobra nada hasta que ganes.</p>
          </div>
        </li>
        <li>
          <div>
            <strong>Puja en vivo.</strong>
            <p className="muted">Cada puja sube al menos $5. Todos ven el nuevo precio al instante.</p>
          </div>
        </li>
        <li>
          <div>
            <strong>El servidor decide.</strong>
            <p className="muted">
              Las pujas se procesan una por una. Si dos llegan al mismo tiempo, la segunda se valida contra el precio nuevo.
            </p>
          </div>
        </li>
        <li>
          <div>
            <strong>Cierre automático y cobro.</strong>
            <p className="muted">A la hora de cierre gana la puja más alta y se cobra a su tarjeta.</p>
          </div>
        </li>
      </ol>
      <Link className="btn btn-primary" to="/subastas" style={{ justifySelf: 'start' }}>
        Ver subastas
      </Link>
    </section>
  );
}

export function NotFound() {
  return (
    <div className="empty">
      <p>No encontramos esta página.</p>
      <Link to="/subastas">Ir a las subastas</Link>
    </div>
  );
}
