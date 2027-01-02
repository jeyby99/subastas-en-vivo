import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, Navigate, useLocation } from 'react-router';
import { api, isDemo, type CardRegistration, type NewCardAnswer, type PendingPayment, type User } from '../api';
import { Icon } from '../components/Icon';
import { PaymentNotice, PurchasesToPay } from '../components/PaymentNotice';
import { RetryButton } from '../components/RetryButton';
import { formatPrice } from '../lib/format';
import { loadErrorText } from '../lib/loadError';
import { CHECK_EVERY_MS, CHECKS, chargeState, formatDeadline, toPay, totalOf, usePendingPayments, type ChargeState } from '../lib/pendingPayments';
import { keys } from '../lib/queries';
import { useSession } from '../lib/session';
import { openCardFields, type CardFields } from '../lib/stripe';
import { useSubmitOnce } from '../lib/submitOnce';
import { useTheme } from '../lib/theme';

/**
 * `replaced`: there was a verified card before, so the API cannot say when the new one takes its place.
 * `paying`: the new card pays the declined purchases, and the API answers for each one (GPW-206).
 */
type Step = 'form' | 'waiting' | 'late' | 'verified' | 'replaced' | 'paying';

/** `error` and `failedAt` come from a query: over the request limit, the button waits as long as the API asks. */
function Problem({ text, error, failedAt = 0, onRetry }: { text: string; error?: unknown; failedAt?: number; onRetry(): void }) {
  return (
    <div className="card-step">
      <p role="alert">{text}</p>
      <RetryButton error={error} failedAt={failedAt} onRetry={onRetry} />
    </div>
  );
}

interface CardFormProps {
  registration: CardRegistration;
  /** What is charged as soon as the card is saved; 0 when nothing is owed. */
  total: number;
  /** Runs before the card is sent. */
  onSend(): void;
  onAccepted(): void;
}

function CardForm({ registration, total, onSend, onAccepted }: CardFormProps) {
  const { shown } = useTheme();
  const box = useRef<HTMLDivElement>(null);
  const fields = useRef<CardFields | null>(null);
  const theme = useRef(shown);
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [attempt, setAttempt] = useState(0);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    let opened: CardFields | null = null;
    const failed = () => {
      if (current) setState('failed');
    };
    openCardFields(registration, theme.current).then((next) => {
      if (!current || !box.current) return;
      opened = next;
      fields.current = next;
      next.mount(box.current, { onReady: () => current && setState((now) => (now === 'failed' ? now : 'ready')), onFailed: failed });
    }).catch(failed);
    return () => {
      current = false;
      fields.current = null;
      opened?.destroy();
    };
  }, [registration, attempt]);

  useEffect(() => {
    theme.current = shown;
    fields.current?.setTheme(shown);
  }, [shown]);

  const save = useSubmitOnce({
    mutationFn: (card: CardFields) => card.confirm(),
    onMutate: () => {
      setError(null);
      onSend();
    },
    onSuccess: (result) => {
      if (result.accepted) onAccepted();
      else setError(result.message);
    },
    onError: () => setError('No pudimos hablar con Stripe. Revisa tu conexión e inténtalo otra vez.'),
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (fields.current && state === 'ready') save.submit(fields.current);
  };

  const retry = () => {
    setState('loading'); // the box of the fields is on screen before they load
    setAttempt((now) => now + 1);
  };

  if (state === 'failed') {
    return <Problem text="No pudimos abrir el formulario seguro de Stripe." onRetry={retry} />;
  }
  return (
    <form className="form" onSubmit={submit}>
      <p className="test-note">
        <Icon name="info" />
        <span>Modo de prueba: usa una tarjeta de prueba de Stripe, nunca una real.</span>
      </p>
      {state === 'loading' && <p className="muted" role="status">Abriendo el formulario seguro…</p>}
      <div ref={box} />
      {error && (
        <p className="field-error" role="alert">
          {error}
        </p>
      )}
      <p className="hint">
        {total > 0
          ? `Al guardarla, aceptas que tu tarjeta quede registrada en Stripe, que se cobren ahora ${formatPrice(total)} en ella y también el precio final de las subastas que ganes.`
          : 'Al guardarla, aceptas que tu tarjeta quede registrada en Stripe y que se cobre en ella el precio final si ganas una subasta.'}
      </p>
      <button className="btn btn-primary btn-block" type="submit" disabled={state !== 'ready' || save.isPending}>
        <Icon name="lock" size={16} /> {save.isPending ? 'Guardando…' : total > 0 ? `Guardar tarjeta y pagar ${formatPrice(total)}` : 'Guardar tarjeta'}
      </button>
    </form>
  );
}

/** Prototype only: there is no Stripe, so these buttons choose what it answers to the new card. */
function DemoCard({ several, onAnswer }: { several: boolean; onAnswer(answer: NewCardAnswer): void }) {
  return (
    <div className="card-step">
      <p>El prototipo no registra tarjetas. Elige qué responde Stripe a la tarjeta nueva:</p>
      <button className="btn btn-primary" type="button" onClick={() => onAnswer('paid')}>
        Simular tarjeta aceptada
      </button>
      {several && (
        <button className="btn btn-secondary" type="button" onClick={() => onAnswer('first-paid')}>
          Simular que solo paga la primera
        </button>
      )}
      <button className="btn btn-secondary" type="button" onClick={() => onAnswer('declined')}>
        Simular tarjeta rechazada
      </button>
    </div>
  );
}

/** A purchase when the card was sent, with the version of its auction to know which answer is new. */
interface Sent extends PendingPayment {
  versionBefore: number | undefined;
}

function ChargeResult({ purchase, state, slow }: { purchase: PendingPayment; state: ChargeState; slow: boolean }) {
  const amount = formatPrice(purchase.amount);
  const item = `«${purchase.title}»`;
  switch (state) {
    case 'paid':
      return (
        <PaymentNotice tone="success" title="Pago confirmado">
          <p>{item} es tuyo por {amount}.</p>
        </PaymentNotice>
      );
    case 'declined':
      return (
        <PaymentNotice tone="danger" title={`No pudimos cobrar ${amount}`}>
          <p>
            La tarjeta nueva también fue rechazada para {item}. Puedes probar con otra hasta el {formatDeadline(purchase.deadline)}. No hay
            penalización.
          </p>
        </PaymentNotice>
      );
    case 'too-late':
      return (
        <PaymentNotice tone="danger" title="El tiempo para pagar ya había terminado">
          <p>Tu tarjeta quedó guardada, pero no se cobró nada por {item}. La subasta cerró sin venta.</p>
        </PaymentNotice>
      );
    default:
      return (
        <PaymentNotice tone="accent" title={slow ? 'El cobro está tardando' : 'Estamos intentando el cobro otra vez'}>
          <p>
            Stripe aceptó tu tarjeta nueva. Estamos cobrando {amount} por {item}. Puedes salir de esta pantalla: el resultado estará en «Mi
            cuenta».
          </p>
        </PaymentNotice>
      );
  }
}

/** The result of each purchase, as the API says it. */
function ChargeResults({ sent, onAnotherCard }: { sent: Sent[]; onAnotherCard(): void }) {
  const client = useQueryClient();
  const [checks, setChecks] = useState(0);
  const auctions = useAuctionsOf(sent);
  const results = sent.map((purchase, index) => ({ purchase, state: chargeState(auctions[index]?.data, purchase.versionBefore) }));
  const charging = results.some(({ state }) => state === 'charging');
  const slow = checks >= CHECKS;

  // The event of each auction is faster. This is for the one that does not arrive.
  const ids = sent.map((purchase) => purchase.auctionId).join(' ');
  useEffect(() => {
    if (!charging || slow) return undefined;
    const timer = window.setTimeout(() => {
      setChecks((done) => done + 1);
      ids.split(' ').forEach((id) => void client.invalidateQueries({ queryKey: keys.auction(id), exact: true }));
    }, CHECK_EVERY_MS);
    return () => window.clearTimeout(timer);
  }, [charging, checks, client, ids, slow]);

  return (
    <>
      {results.map(({ purchase, state }) => (
        <ChargeResult key={purchase.auctionId} purchase={purchase} state={state} slow={slow} />
      ))}
      {charging && slow && (
        <button className="btn btn-secondary" type="button" onClick={() => setChecks(0)}>
          Comprobar otra vez
        </button>
      )}
      {!charging && results.some(({ state }) => state === 'declined') && (
        <button className="btn btn-primary" type="button" onClick={onAnotherCard}>
          Usar otra tarjeta
        </button>
      )}
      <Link className="btn btn-secondary" to={sent.length === 1 ? `/subastas/${sent[0]!.auctionId}` : '/cuenta'}>
        {sent.length === 1 ? 'Volver a la subasta' : 'Ir a mi cuenta'}
      </Link>
    </>
  );
}

const useAuctionsOf = (purchases: PendingPayment[]) =>
  useQueries({
    queries: purchases.map(({ auctionId }) => ({
      queryKey: keys.auction(auctionId),
      queryFn: () => api.getAuction(auctionId),
      refetchOnMount: 'always' as const,
    })),
  });

/** Asks the API until the signed event of Stripe has verified the card. The answer to the browser is not a proof. */
async function waitForCard(refresh: () => Promise<User | null>, isCurrent: () => boolean): Promise<boolean> {
  for (let check = 0; check < CHECKS && isCurrent(); check += 1) {
    if (check > 0) await new Promise((resolve) => window.setTimeout(resolve, CHECK_EVERY_MS));
    if (!isCurrent()) return false;
    // One failed check is not an answer: the next one tries again.
    const user = await refresh().catch(() => null);
    if (user?.cardVerified) return true;
  }
  return false;
}

/** The card of the buyer (GPW-66, docs/specs/GPW-66-card-form.md). */
export function Card() {
  const { user, token, ready, refresh } = useSession();
  /** The room that asked for a card before a bid: the way back to it. */
  const from = (useLocation().state as { from?: unknown } | null)?.from;
  const room = typeof from === 'string' && from.startsWith('/subastas/') ? from : null;
  const [step, setStep] = useState<Step>('form');
  const owed = usePendingPayments();
  // Every purchase seen in this visit: one whose time ends while the page is open leaves `owed`, and the
  // person must still know that it was too late.
  const [seen, setSeen] = useState<PendingPayment[]>([]);
  const added = owed.filter((purchase) => !seen.some((known) => known.auctionId === purchase.auctionId));
  if (added.length > 0) setSeen([...seen, ...added]);
  const auctions = useAuctionsOf(seen);
  const sent = useRef<Sent[]>([]);
  const [round, setRound] = useState(0);
  const current = useRef(true);
  const hadCard = useRef(false);
  const result = useRef<HTMLDivElement>(null);
  useEffect(() => {
    current.current = true;
    return () => {
      current.current = false;
    };
  }, []);

  const registration = useQuery({
    queryKey: ['card-registration', token, round],
    queryFn: () => api.startCardRegistration(token!),
    enabled: Boolean(token) && !isDemo,
    // Each visit starts one registration, and its secret leaves the memory with the screen.
    gcTime: 0,
    staleTime: Infinity,
    retry: false,
    refetchOnReconnect: false,
    networkMode: 'always',
  });

  // The form and its button are gone: the keyboard and the screen reader go on from the result.
  useEffect(() => {
    if (step !== 'form') result.current?.focus();
  }, [step]);

  if (ready && !user) return <Navigate to="/ingresar" state={{ from: '/cuenta/tarjeta' }} replace />;
  if (!user) return null;

  const check = async () => {
    setStep('waiting');
    const verified = await waitForCard(refresh, () => current.current);
    if (current.current) setStep(verified ? 'verified' : 'late');
  };
  const ended = seen.filter((_, index) => auctions[index]?.data?.outcome === 'CLOSED_WITHOUT_SALE');
  const send = () => {
    sent.current = seen.flatMap((purchase, index) => {
      const auction = auctions[index]?.data;
      if (auction?.outcome === 'SOLD') return [];
      // A charge of the old card in progress can still fail once before the new card is used.
      const versionBefore = auction && auction.version + (auction.paymentStatus === 'PENDING' ? 1 : 0);
      return [{ ...purchase, versionBefore }];
    });
  };
  const anotherCard = () => {
    setSeen(owed);
    setRound((done) => done + 1); // the registration of the last card is already used
    setStep('form');
  };
  const accepted = () => {
    if (sent.current.length > 0) setStep('paying');
    else if (hadCard.current) setStep('replaced');
    else void check();
  };
  if (step === 'form') hadCard.current = user.cardVerified;

  const due = toPay(owed);
  const content = () => {
    // Without the version of each auction, the answer to the new card looks the same as the old one.
    if (auctions.some((auction) => auction.isPending)) return <p className="muted card-step" role="status">Preparando el registro…</p>;
    if (isDemo && due.length > 0) {
      return (
        <DemoCard
          several={due.length > 1}
          onAnswer={(answer) => {
            send();
            void api.simulateNewCard(token!, answer).then(accepted);
          }}
        />
      );
    }
    if (isDemo) return <p className="card-step">El prototipo no registra tarjetas: todas las cuentas de ejemplo ya tienen una.</p>;
    if (registration.isError) {
      return (
        <Problem
          text={loadErrorText(registration.error, 'El registro de tarjetas no está disponible en este momento.')}
          error={registration.error}
          failedAt={registration.errorUpdatedAt}
          onRetry={() => void registration.refetch()}
        />
      );
    }
    if (!registration.data) return <p className="muted card-step" role="status">Preparando el registro…</p>;
    return <CardForm registration={registration.data} total={totalOf(due)} onSend={send} onAccepted={accepted} />;
  };

  return (
    <>
      <Link className="back wide-only" to="/cuenta">
        <Icon name="arrowLeft" size={16} /> Mi cuenta
      </Link>
      <section className="panel card-panel">
        <h1>{user.cardVerified && step === 'form' ? 'Cambiar tu tarjeta' : 'Tu tarjeta'}</h1>
        {step === 'form' ? (
          <>
            <p className="muted">
              Los datos van directo a Stripe: esta app no los ve ni los guarda.
              {user.cardVerified && ' Tu tarjeta actual sigue activa hasta que Stripe confirme la nueva.'}
            </p>
            {ended.map((purchase) => (
              <PaymentNotice key={purchase.auctionId} tone="danger" title="Se acabó el tiempo para pagar">
                <p>«{purchase.title}» cerró sin venta y no se cobró nada.</p>
              </PaymentNotice>
            ))}
            {owed.length > 0 && <PurchasesToPay owed={owed} />}
            {content()}
          </>
        ) : (
          <div className="card-step" ref={result} tabIndex={-1} role="status">
            {step === 'paying' && <ChargeResults sent={sent.current} onAnotherCard={anotherCard} />}
            {step === 'waiting' && <p>Stripe aceptó tu tarjeta. Esperando la confirmación…</p>}
            {step === 'late' && (
              <>
                <p>Stripe aceptó tu tarjeta, pero la confirmación está tardando. No hace falta que la escribas otra vez.</p>
                <button className="btn btn-secondary" type="button" onClick={() => void check()}>
                  Comprobar otra vez
                </button>
              </>
            )}
            {step === 'verified' && (
              <p className="card-ok">
                <Icon name="check" /> Tarjeta verificada. Si ganas una subasta, se cobra en ella.
              </p>
            )}
            {step === 'replaced' && (
              <p className="card-ok">
                <Icon name="check" /> Stripe aceptó tu tarjeta nueva. Reemplaza a la anterior en unos segundos.
              </p>
            )}
            {step !== 'waiting' && step !== 'paying' && (
              <Link className="btn btn-primary" to={room ?? '/subastas'}>
                {room ? 'Volver a la subasta' : 'Ver subastas'}
              </Link>
            )}
          </div>
        )}
      </section>
    </>
  );
}
