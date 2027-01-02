import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useParams } from 'react-router';
import { api, isApiError, isDemo, type Auction, type Bid, type PendingPayment, type User } from '../api';
import { minimumBid } from '../api/mock/engine';
import { Countdown, ProductThumb, StatusBadge } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { RetryButton } from '../components/RetryButton';
import { describeBidError } from '../lib/bidError';
import { bidStatusView } from '../lib/bidStatus';
import { useOnline } from '../lib/connection';
import { formatAgo, formatPrice, newIdempotencyKey } from '../lib/format';
import { loadErrorText } from '../lib/loadError';
import { blockedText, formatDeadline, toPay, usePendingPayments } from '../lib/pendingPayments';
import { addBid, keys, useAuction, useBidHistory, useClosingFallback, useNow, useWatchAuction } from '../lib/queries';
import { auctionResult } from '../lib/result';
import { useSession } from '../lib/session';
import { useLiveStore } from '../stores/live';

/** One room per auction: the key drops the notices and the bid attempt of the previous room. */
export function AuctionRoom() {
  const { id = '' } = useParams();
  return <Room key={id} id={id} />;
}

/** The way back to the list. On phones it takes the place of the site header, also while the room loads. */
function RoomHeader({ title }: { title?: string }) {
  return (
    <div className="room-header">
      <Link className="back" to="/subastas">
        <Icon name="arrowLeft" size={16} /> <span>Todas las subastas</span>
      </Link>
      {/* Hidden from screen readers: the h1 already names the page. */}
      <span className="room-header-title" aria-hidden="true">
        {title}
      </span>
    </div>
  );
}

/** Why bidding waits after a lost connection (GPW-78). */
function ConnectionNotice({ online, failed, retry }: { online: boolean; failed: boolean; retry: ReactNode }) {
  if (!online) {
    return (
      <div className="toast error" role="alert">
        <Icon name="info" />
        Sin conexión. Estamos reconectando; mientras tanto no puedes pujar.
      </div>
    );
  }
  if (!failed) {
    return (
      <div className="toast" role="status">
        <Icon name="info" />
        Conexión recuperada. Actualizando el precio; mientras tanto no puedes pujar.
      </div>
    );
  }
  return (
    <div className="toast error" role="alert">
      <Icon name="info" />
      <span>No pudimos actualizar la subasta. El precio puede haber cambiado, así que no puedes pujar.</span>
      {retry}
    </div>
  );
}

function Room({ id }: { id: string }) {
  const { data: auction, isPending, error, errorUpdatedAt, refetch } = useAuction(id);
  const { data: history, error: historyError, errorUpdatedAt: historyFailedAt } = useBidHistory(id);
  useWatchAuction(id);
  const { user } = useSession();
  const now = useNow();
  useClosingFallback(auction ? [auction] : undefined, now, keys.auction(id));
  const [toast, setToast] = useState<Toast | null>(null);
  const client = useQueryClient();
  const online = useOnline();

  // GPW-78: a drop makes the data stale, and only a reload that succeeds makes it fresh again. Over STOMP
  // the resync of useWatchAuction reloads too; this also covers a short drop it did not see.
  const [data, setData] = useState<'fresh' | 'stale' | 'failed'>('fresh');
  useEffect(() => {
    if (!online) {
      setData('stale');
      setToast((shown) => (shown?.text === BACK_ONLINE ? null : shown));
      return undefined;
    }
    if (data !== 'stale') return undefined;
    // Dropped again before the answer: that answer no longer says that the data is fresh.
    let current = true;
    // Without throwOnError the promise also resolves when the reload fails.
    client.invalidateQueries({ queryKey: keys.auction(id) }, { throwOnError: true }).then(
      () => {
        if (!current) return;
        setData('fresh');
        setToast({ kind: 'ok', text: BACK_ONLINE });
      },
      () => {
        if (current) setData('failed');
      },
    );
    return () => {
      current = false;
    };
  }, [client, data, id, online]);

  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(null), 5000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  if (isPending) {
    return (
      <>
        <RoomHeader />
        <p className="muted page-loading">{online ? 'Cargando subasta…' : 'Sin conexión. Cargaremos la subasta cuando vuelva.'}</p>
      </>
    );
  }
  if (isApiError(error) && error.code === 'NOT_FOUND') {
    return (
      <div className="empty">
        <p>Esta subasta no existe.</p>
        <Link to="/subastas">Volver a las subastas</Link>
      </div>
    );
  }
  // A failed reload keeps the last data, so an open room (and the bid being sent in it) stays on screen.
  if (!auction) {
    return (
      <div className="empty">
        <p role="alert">{loadErrorText(error, 'No pudimos cargar la subasta.')}</p>
        <RetryButton error={error} failedAt={errorUpdatedAt} onRetry={() => void refetch()} />
      </div>
    );
  }

  const upToDate = online && data === 'fresh';
  const notice = upToDate ? null : (
    <ConnectionNotice
      online={online}
      failed={data === 'failed'}
      // The reload also asks for the bids, and they can be the only part that failed.
      retry={
        <RetryButton
          small
          error={error ?? historyError}
          failedAt={error ? errorUpdatedAt : historyFailedAt}
          onRetry={() => setData('stale')}
        />
      }
    />
  );

  return (
    <>
      <RoomHeader title={auction.title} />
      {notice && <div className="room-notice">{notice}</div>}
      {toast && (
        <div className={toast.kind === 'ok' ? 'toast' : `toast ${toast.kind}`} role={toast.kind === 'outbid' ? 'alert' : 'status'}>
          <Icon name={toast.kind === 'ok' ? 'check' : 'info'} />
          {toast.text}
        </div>
      )}
      <div className="room">
        <div className="room-info">
          <div className="room-media">
            <ProductThumb auction={auction} size={48} eager />
          </div>
          <div>
            <StatusBadge auction={auction} now={now} />
          </div>
          <h1>{auction.title}</h1>
          <p className="seller">
            <Icon name="user" size={14} /> Vende {auction.sellerName} · {auction.sellerCity}, Ecuador
          </p>
          <p>{auction.description}</p>
          <div className="stats">
            <div className="stat">
              <span>Precio inicial</span>
              <strong>{formatPrice(auction.startingPrice)}</strong>
            </div>
            <div className="stat">
              <span>Pujas</span>
              <strong>{auction.bidCount}</strong>
            </div>
            <div className="stat">
              <span>Siguiendo</span>
              <strong>{auction.watchers}</strong>
            </div>
          </div>
        </div>

        <BidPanel auction={auction} history={history} user={user} now={now} upToDate={upToDate} notice={notice} onResult={setToast} />
      </div>
    </>
  );
}

const BACK_ONLINE = 'Conexión recuperada. El precio está actualizado.';

/** A short notice at the top of the room. `outbid` is the in-app notification of GPW-77. */
interface Toast {
  kind: 'ok' | 'error' | 'outbid';
  text: string;
}

interface BidPanelProps {
  auction: Auction;
  /** Undefined until it loads: only an empty list means that there are no bids. */
  history: Bid[] | undefined;
  user: User | null;
  now: number;
  /** False while the room may show a stale price: bidding waits for the connection and the reload (GPW-78). */
  upToDate: boolean;
  /** The reason, repeated in the bar of the phones, where the top of the page may be out of sight (GPW-232). */
  notice: ReactNode;
  onResult(toast: Toast): void;
}

/** Ids of the messages that describe the amount field, or undefined when there is none. */
function describedBy(invalidAmount: boolean, failedBid: boolean): string | undefined {
  const ids = [invalidAmount && 'bid-amount-error', failedBid && 'bid-error'].filter(Boolean);
  return ids.length > 0 ? ids.join(' ') : undefined;
}

/** Shown instead of the bid history while it loads or when it could not be loaded. */
function HistoryPending({ auctionId }: { auctionId: string }) {
  const { isError, error, errorUpdatedAt, refetch } = useBidHistory(auctionId);
  if (!isError) return <p className="bid-note">Cargando pujas…</p>;
  return (
    <div className="history-error">
      <p className="bid-note" role="alert">{loadErrorText(error, 'No pudimos cargar las pujas.')}</p>
      <RetryButton small error={error} failedAt={errorUpdatedAt} onRetry={() => void refetch()} />
    </div>
  );
}

/** Mobile / Payment Bar (GPW-206): why the charge failed or why the user cannot bid, and the way to pay. */
function PaymentMessage({ text, pay }: { text: string; pay: string | null }) {
  return (
    <>
      <p className={pay ? 'bid-status message failed' : 'bid-status message pending'} role="status">
        <Icon name={pay ? 'info' : 'clock'} />
        <span>{text}</span>
      </p>
      {pay && (
        <Link className="btn btn-gold btn-block" to="/cuenta/tarjeta">
          {pay}
        </Link>
      )}
    </>
  );
}

function ownPaymentText({ amount, deadline, paymentStatus }: PendingPayment): string {
  if (paymentStatus === 'PENDING') return `Estamos cobrando ${formatPrice(amount)} en tu tarjeta nueva.`;
  return `No pudimos cobrar ${formatPrice(amount)}. Paga antes del ${formatDeadline(deadline)}. No hay penalización.`;
}

/**
 * Organisms / Bid Panel. States: Open, Pending, Leading, Outbid, Won, Closed.
 * On phones `.bid-bar` stays above the navigation and the rest scrolls with the page (GPW-232, app.css).
 */
function BidPanel({ auction, history, user, now, upToDate, notice, onResult }: BidPanelProps) {
  const { token } = useSession();
  const client = useQueryClient();
  const location = useLocation();
  const minimum = minimumBid(auction);
  const result = auctionResult(auction, now, user?.id ?? null);
  // The browser clock only stops new bids; the result itself comes from the server (GPW-134).
  const closed = result.kind !== 'live' && result.kind !== 'ending';
  const isSeller = user?.id === auction.sellerId;
  const owed = usePendingPayments();
  /** The declined payment of this auction, only for its winner. */
  const ownPayment = closed ? owed.find((purchase) => purchase.auctionId === auction.id) : undefined;
  const couldBid = !closed && !!user && !isSeller;
  const canBid = couldBid && owed.length === 0;
  const leading = !!user && auction.leaderId === user.id;
  const myLastBid = user ? history?.find((bid) => bid.bidderId === user.id) : undefined;

  const form = useForm<{ amount: number }>({ defaultValues: { amount: minimum } });
  const { register, handleSubmit, setValue, setFocus, formState } = form;
  // Why the last bid failed (GPW-76). It stays next to the form until the buyer changes the amount or bids again.
  const [bidError, setBidError] = useState<string | null>(null);
  // Only the API knows if a bid needs a card here: where payments are off, nobody can register one (GPW-66).
  const [cardRequired, setCardRequired] = useState(false);
  const needsCard = canBid && cardRequired && !user?.cardVerified;

  // Keep the suggested amount at the new minimum whenever someone else raises the price.
  useEffect(() => {
    setValue('amount', minimum, { shouldValidate: false });
  }, [minimum, setValue]);

  // One bid attempt, one Idempotency-Key. When a request fails without an answer from the API (network
  // failure or 5xx), the bid may have been saved, so sending the same amount again reuses the key and
  // the API answers with the first bid instead of creating a second one.
  const attempt = useRef<{ amount: number; key: string } | null>(null);
  const keyFor = (amount: number) => {
    if (attempt.current?.amount !== amount) attempt.current = { amount, key: newIdempotencyKey() };
    return attempt.current.key;
  };

  const placeBid = useMutation({
    mutationFn: ({ amount, key }: { amount: number; key: string }) => api.placeBid(token!, auction.id, amount, key),
    // A retry sends the same variables, so the same key. Contract errors are final answers.
    retry: (failures, error) => failures < 1 && !isApiError(error),
    retryDelay: 1000,
    // Without a connection it fails at once. By default it would wait and be sent later, for an old price.
    networkMode: 'always',
    // The pending bid stays out of the TanStack cache: going back to a copy taken before the bid would
    // erase the events that arrived in between (GPW-231).
    onMutate: ({ amount, key }) => {
      setBidError(null);
      if (user) useLiveStore.getState().startBid(auction.id, { key, amount, bidderId: user.id });
    },
    onSettled: (_bid, _error, { key }) => useLiveStore.getState().endBid(auction.id, key),
    onSuccess: (bid) => {
      // It takes the place of the pending one at once, without waiting for the event or the reload.
      client.setQueryData<Bid[]>(keys.bids(auction.id), (bids) => addBid(bids, bid));
      attempt.current = null;
      onResult({ kind: 'ok', text: `Puja registrada. Eres el mejor postor con ${formatPrice(bid.amount)}.` });
      void client.invalidateQueries({ queryKey: keys.auction(auction.id) });
    },
    onError: (error) => {
      if (isApiError(error)) attempt.current = null;
      // The user says what is owed, and its answer puts the way to pay in the place of the form (GPW-206).
      if (isApiError(error) && error.code === 'PAYMENT_PENDING') void client.invalidateQueries({ queryKey: keys.me(token!) });
      if (isApiError(error) && error.code === 'CARD_REQUIRED') setCardRequired(true);
      const { text, minimum: serverMinimum } = describeBidError(error);
      setBidError(text);
      // The server knows the real minimum now: put it in the field so one click bids again.
      if (serverMinimum !== null) {
        setValue('amount', serverMinimum, { shouldValidate: false });
        setFocus('amount');
      }
      void client.invalidateQueries({ queryKey: keys.auction(auction.id) });
    },
  });

  const pending = useLiveStore((state) => state.pendingBid[auction.id]);
  // The event can arrive before the answer: then the real bid is already in the history. While the room is
  // not up to date nobody knows what happened with the bid, so it is not shown as on its way.
  const pendingBid =
    pending && upToDate && pending.bidderId === user?.id && !history?.some((bid) => bid.idempotencyKey === pending.key)
      ? pending
      : null;
  // The store also knows about a bid sent before leaving the room and coming back.
  const sending = placeBid.isPending || (!!pending && pending.bidderId === user?.id);

  const rival = useMutation({
    mutationFn: () => api.simulateRivalBid(auction.id),
    onError: (error) => onResult({ kind: 'error', text: isApiError(error) ? error.message : 'No se pudo simular.' }),
  });

  const closeNow = async () => {
    await api.closeNow(auction.id);
    await client.invalidateQueries({ queryKey: keys.auction(auction.id) });
  };

  const payment = useMutation({
    mutationFn: () => api.simulatePayment(auction.id),
    onError: (error) => onResult({ kind: 'error', text: isApiError(error) ? error.message : 'No se pudo simular.' }),
  });
  const declined = useMutation({
    mutationFn: () => api.simulateDeclinedPayment(auction.id),
    onError: (error) => onResult({ kind: 'error', text: isApiError(error) ? error.message : 'No se pudo simular.' }),
  });
  const canSimulatePayment = result.kind === 'closed' && !!auction.winner && auction.outcome === 'PENDING';

  const status = bidStatusView({
    closed: closed && result.panel ? { tone: result.tone, panel: result.panel } : null,
    sending,
    leading,
    hasBid: !!myLastBid,
    currentPrice: auction.currentPrice,
  });

  // In-app notification when the buyer stops leading while the auction is open (GPW-77). Only a change
  // seen in this room counts: opening a room where the buyer is already outbid shows the status, no notice.
  const ledBefore = useRef(leading);
  useEffect(() => {
    if (ledBefore.current && !leading && !closed && user) {
      onResult({ kind: 'outbid', text: `Te superaron: la puja actual es ${formatPrice(auction.currentPrice)}.` });
    }
    ledBefore.current = leading;
  }, [leading, closed, user, auction.currentPrice, onResult]);

  return (
    <aside className="bid-panel" aria-label="Panel de pujas">
      <div className="bid-bar">
        {/* CSS shows only one of the two copies, so a screen reader finds one too. */}
        {notice && <div className="bid-bar-notice">{notice}</div>}
        <div className="bid-panel-head">
          <div>
            <p className="label">
              {result.kind === 'closed' || result.kind === 'sold'
                ? 'Precio final'
                : closed && auction.bidCount > 0 && result.kind === 'unsold'
                  ? 'Última puja'
                : auction.bidCount > 0
                  ? 'Puja actual'
                  : 'Precio inicial'}
            </p>
            <p className="price-xl" aria-live="polite">
              {formatPrice(auction.currentPrice)}
            </p>
          </div>
          <Countdown closesAt={auction.closesAt} now={now} />
        </div>

        {ownPayment ? (
          <PaymentMessage text={ownPaymentText(ownPayment)} pay={ownPayment.paymentStatus === 'FAILED' ? 'Cambiar tarjeta y pagar' : null} />
        ) : status && (
          <p className={`bid-status ${status.className}`} role="status">
            {['leading', 'won', 'sold'].includes(status.className) ? <Icon name="check" size={16} /> : null}
            {status.text}
          </p>
        )}

        {!closed && !user && (
          <Link className="btn btn-gold btn-block" to="/ingresar" state={{ from: location.pathname }}>
            Ingresa para pujar
          </Link>
        )}
        {!closed && isSeller && <p className="bid-note">Es tu subasta: no puedes pujar en ella.</p>}
        {couldBid && owed.length > 0 && <PaymentMessage text={blockedText(owed)} pay={toPay(owed).length > 0 ? 'Ir al pago' : null} />}
        {needsCard && (
          <>
            <p className="bid-status message pending" role="alert">
              <Icon name="lock" />
              <span>Para pujar, primero registra tu tarjeta. Solo se cobra si ganas.</span>
            </p>
            <Link className="btn btn-gold btn-block" to="/cuenta/tarjeta" state={{ from: location.pathname }}>
              Registrar tarjeta
            </Link>
          </>
        )}
        {canBid && !needsCard && (
          <form
            className="bid-form"
            noValidate
            onSubmit={handleSubmit(({ amount }) => {
              if (upToDate) placeBid.mutate({ amount, key: keyFor(amount) });
            })}
          >
            <label className="sr-only" htmlFor="bid-amount">
              Monto de tu puja en dólares
            </label>
            <input
              id="bid-amount"
              type="number"
              inputMode="decimal"
              step="1"
              min={minimum}
              aria-invalid={!!formState.errors.amount}
              aria-describedby={describedBy(!!formState.errors.amount, !!bidError)}
              {...register('amount', {
                valueAsNumber: true,
                required: 'Ingresa un monto.',
                min: { value: minimum, message: `La puja mínima es ${formatPrice(minimum)}.` },
                onChange: () => setBidError(null),
              })}
            />
            <button className="btn btn-gold" type="submit" disabled={sending || !upToDate}>
              {sending ? 'Enviando…' : `Pujar ${formatPrice(form.watch('amount') || minimum)}`}
            </button>
            {formState.errors.amount && (
              <p id="bid-amount-error" className="field-error" role="alert">
                {formState.errors.amount.message}
              </p>
            )}
            {bidError && (
              <p id="bid-error" className="field-error" role="alert">
                {bidError}
              </p>
            )}
          </form>
        )}
      </div>

      <section className="history">
        <h2>Historial de pujas</h2>
        {pendingBid && (
          <p className="bid-pending">
            <span>Tú</span>
            <strong>{formatPrice(pendingBid.amount)}</strong>
            <span>Enviando</span>
          </p>
        )}
        {!history ? (
          <HistoryPending auctionId={auction.id} />
        ) : history.length === 0 ? (
          !pendingBid && <p className="bid-note">Aún no hay pujas. ¡Sé el primero!</p>
        ) : (
          <ol>
            {history.slice(0, 8).map((bid) => {
              const mine = bid.bidderId === user?.id;
              return (
                <li key={bid.id} className={mine ? 'mine' : undefined}>
                  <span>{mine ? 'Tú' : bid.bidderName}</span>
                  <strong>{formatPrice(bid.amount)}</strong>
                  <time dateTime={bid.createdAt}>{formatAgo(bid.createdAt, now)}</time>
                </li>
              );
            })}
          </ol>
        )}
      </section>

      {canBid && !needsCard && (
        <p className="bid-note card-note">
          <Icon name="lock" size={14} /> Solo se cobra a tu tarjeta si ganas.
        </p>
      )}

      {isDemo && !closed && (
        <details className="presenter">
          <summary>Controles de demostración</summary>
          <p className="bid-note">Simulan lo que haría otro usuario o el servidor.</p>
          <div className="row">
            <button className="btn btn-sm" type="button" onClick={() => rival.mutate()} disabled={rival.isPending}>
              Otro usuario puja
            </button>
            <button className="btn btn-sm" type="button" onClick={() => void closeNow()}>
              Cerrar ahora
            </button>
          </div>
        </details>
      )}
      {isDemo && canSimulatePayment && (
        <details className="presenter">
          <summary>Controles de demostración</summary>
          <p className="bid-note">Simula la respuesta al cobro que enviaría Stripe.</p>
          <div className="row">
            <button className="btn btn-sm" type="button" onClick={() => payment.mutate()} disabled={payment.isPending}>
              Simular pago aprobado
            </button>
            {auction.paymentStatus === 'FAILED' ? (
              <button className="btn btn-sm" type="button" onClick={() => void api.endPaymentWindow(auction.id)}>
                Terminar el plazo
              </button>
            ) : (
              <button className="btn btn-sm" type="button" onClick={() => declined.mutate()} disabled={declined.isPending}>
                Simular pago rechazado
              </button>
            )}
          </div>
        </details>
      )}
    </aside>
  );
}
