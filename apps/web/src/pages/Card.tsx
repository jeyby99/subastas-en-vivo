import { useQuery } from '@tanstack/react-query';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, Navigate } from 'react-router';
import { api, isDemo, type CardRegistration, type User } from '../api';
import { Icon } from '../components/Icon';
import { useSession } from '../lib/session';
import { openCardFields, type CardFields } from '../lib/stripe';
import { useSubmitOnce } from '../lib/submitOnce';
import { useTheme } from '../lib/theme';

const CHECK_EVERY_MS = 2_000;
const CHECKS = 10;

/** `replaced`: there was a verified card before, so the API cannot say when the new one takes its place. */
type Step = 'form' | 'waiting' | 'late' | 'verified' | 'replaced';

function Problem({ text, onRetry }: { text: string; onRetry(): void }) {
  return (
    <div className="card-step" role="alert">
      <p>{text}</p>
      <button className="btn btn-secondary" type="button" onClick={onRetry}>
        Reintentar
      </button>
    </div>
  );
}

function CardForm({ registration, onAccepted }: { registration: CardRegistration; onAccepted(): void }) {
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
    onMutate: () => setError(null),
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
        Al guardarla, aceptas que tu tarjeta quede registrada en Stripe y que se cobre en ella el precio final si ganas una subasta.
      </p>
      <button className="btn btn-primary btn-block" type="submit" disabled={state !== 'ready' || save.isPending}>
        <Icon name="lock" size={16} /> {save.isPending ? 'Guardando…' : 'Guardar tarjeta'}
      </button>
    </form>
  );
}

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
  const [step, setStep] = useState<Step>('form');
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
    queryKey: ['card-registration', token],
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
  const accepted = () => {
    if (hadCard.current) setStep('replaced');
    else void check();
  };
  if (step === 'form') hadCard.current = user.cardVerified;

  const content = () => {
    if (isDemo) return <p className="card-step">El prototipo no registra tarjetas: todas las cuentas de ejemplo ya tienen una.</p>;
    if (registration.isError) {
      return <Problem text="El registro de tarjetas no está disponible en este momento." onRetry={() => void registration.refetch()} />;
    }
    if (!registration.data) return <p className="muted card-step" role="status">Preparando el registro…</p>;
    return <CardForm registration={registration.data} onAccepted={accepted} />;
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
            {content()}
          </>
        ) : (
          <div className="card-step" ref={result} tabIndex={-1} role="status">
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
            {step !== 'waiting' && (
              <Link className="btn btn-primary" to="/subastas">
                Ver subastas
              </Link>
            )}
          </div>
        )}
      </section>
    </>
  );
}
