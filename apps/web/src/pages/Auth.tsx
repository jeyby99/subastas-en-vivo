import { useState } from 'react';
import { useForm, type FieldValues, type Path, type UseFormSetError } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router';
import { isApiError, isDemo } from '../api';
import { DEMO_BUYER_EMAIL, DEMO_PASSWORD, DEMO_SELLER_EMAIL } from '../api/mock/seed';
import { ProductThumb } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { useSession } from '../lib/session';
import { useSubmitOnce } from '../lib/submitOnce';
import { useSessionStore } from '../stores/session';

function useRedirectBack() {
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/subastas';
  return () => navigate(from, { replace: true });
}

/** Spanish text for a `VALIDATION_ERROR` of the API on a sign-up or sign-in field (`params.field`). */
const FIELD_MESSAGES: Record<string, string> = {
  displayName: 'El nombre debe tener entre 2 y 60 caracteres.',
  email: 'Revisa el formato del correo.',
  password: 'La contraseña debe tener entre 8 caracteres y 72 bytes.',
  city: 'La ciudad debe tener entre 2 y 60 caracteres.',
};

/**
 * Shows an API error where it belongs: on the form field it names (`EMAIL_TAKEN` on the email,
 * `VALIDATION_ERROR` on `params.field`), or else as a message above the form.
 * Returns the message for the top of the form, or null when a field shows it.
 */
function placeApiError<T extends FieldValues>(
  caught: unknown,
  fields: readonly Path<T>[],
  setFieldError: UseFormSetError<T>,
  fallback: string,
): string | null {
  if (!isApiError(caught)) return fallback;
  const named = caught.code === 'EMAIL_TAKEN' ? 'email' : caught.code === 'VALIDATION_ERROR' ? caught.params?.field : undefined;
  const field = fields.find((candidate) => candidate === named);
  if (!field) return caught.message;
  const message = caught.code === 'EMAIL_TAKEN' ? caught.message : (FIELD_MESSAGES[field] ?? caught.message);
  setFieldError(field, { type: 'server', message }, { shouldFocus: true });
  return null;
}

/** At most 72 bytes: the part of a password that BCrypt uses (contract of /api/auth/register). */
function fitsBcrypt(password: string) {
  return new TextEncoder().encode(password).length <= 72;
}

function textBetween2And60(value: string) {
  const length = value.trim().length;
  return length >= 2 && length <= 60;
}

function Promo() {
  return (
    <section className="auth-promo">
      <img src="/icons/icon-192.png" alt="" width={88} height={88} />
      <h2>Convierte lo que no usas en una subasta en vivo.</h2>
      <p>Publica en dos minutos. Los compradores pujan en tiempo real y el servidor cierra la subasta a tiempo.</p>
      <div className="thumb-row" aria-hidden="true">
        {(['CAMERAS', 'MUSIC', 'BIKES', 'HOME'] as const).map((category) => (
          <ProductThumb key={category} auction={{ category }} size={24} />
        ))}
      </div>
    </section>
  );
}

/** Organisms / Sign In Form. */
export function Login() {
  const { login } = useSession();
  const { state } = useLocation();
  const back = useRedirectBack();
  const expired = useSessionStore((state) => state.expired);
  const [error, setError] = useState<string | null>(expired ? 'Tu sesión expiró. Ingresa de nuevo.' : null);
  const { register, handleSubmit, setValue, setError: setFieldError, formState } = useForm<{ email: string; password: string }>();

  const signIn = useSubmitOnce({
    mutationFn: ({ email, password }: { email: string; password: string }) => login(email, password),
    onMutate: () => setError(null),
    onSuccess: back,
    onError: (caught) => setError(placeApiError(caught, ['email', 'password'], setFieldError, 'No pudimos iniciar sesión.')),
  });
  const submit = handleSubmit(signIn.submit);

  const fillDemo = (email: string) => {
    setValue('email', email);
    setValue('password', DEMO_PASSWORD);
  };

  return (
    <div className="auth">
      <Promo />
      <section className="panel">
        <h1>Bienvenido de nuevo</h1>
        <p className="muted">Ingresa para publicar artículos y seguir tus pujas.</p>
        <form className="form" onSubmit={submit} noValidate>
          {error && (
            <p className="toast error" role="alert">
              <span className="phone-only">
                <Icon name="info" />
              </span>
              {error}
            </p>
          )}
          <label className="field">
            Correo electrónico
            <input
              type="email"
              autoComplete="email"
              placeholder="tu@correo.com"
              aria-invalid={!!formState.errors.email}
              {...register('email', { required: 'Ingresa tu correo.' })}
            />
            {formState.errors.email && <span className="field-error">{formState.errors.email.message}</span>}
          </label>
          <label className="field">
            Contraseña
            <input
              type="password"
              autoComplete="current-password"
              aria-invalid={!!formState.errors.password}
              {...register('password', { required: 'Ingresa tu contraseña.' })}
            />
            {formState.errors.password && <span className="field-error">{formState.errors.password.message}</span>}
          </label>
          <button className="btn btn-primary btn-block" type="submit" disabled={signIn.isPending}>
            {signIn.isPending ? 'Ingresando…' : 'Ingresar'}
          </button>
        </form>
        <p className="muted auth-link">
          <Link to="/crear-cuenta" state={state}>
            Crear una cuenta
          </Link>
        </p>
        {isDemo && (
          <div className="demo-accounts">
            <strong>Cuentas de demostración</strong> (contraseña <code>{DEMO_PASSWORD}</code>):
            <br />
            <button type="button" onClick={() => fillDemo(DEMO_BUYER_EMAIL)}>
              Comprador
            </button>{' '}
            ·{' '}
            <button type="button" onClick={() => fillDemo(DEMO_SELLER_EMAIL)}>
              Vendedora de la cámara
            </button>
          </div>
        )}
      </section>
    </div>
  );
}

interface SignUpForm {
  displayName: string;
  email: string;
  city: string;
  password: string;
  confirm: string;
  terms: boolean;
}

export function SignUp() {
  const session = useSession();
  const { state } = useLocation();
  const back = useRedirectBack();
  const [error, setError] = useState<string | null>(null);
  const { register, handleSubmit, getValues, setError: setFieldError, formState } = useForm<SignUpForm>({ defaultValues: { city: 'Quito' } });
  const errors = formState.errors;

  const signUp = useSubmitOnce({
    mutationFn: ({ displayName, email, city, password }: SignUpForm) => session.register({ displayName, email, city, password }),
    onMutate: () => setError(null),
    onSuccess: back,
    onError: (caught) =>
      setError(placeApiError(caught, ['displayName', 'email', 'city', 'password'], setFieldError, 'No pudimos crear tu cuenta.')),
  });
  const submit = handleSubmit(signUp.submit);

  return (
    <div className="auth">
      <Promo />
      <section className="panel">
        <h1>Crear cuenta</h1>
        <p className="muted">Solo puja quien tiene una tarjeta verificada. No cobramos nada hasta que ganes.</p>
        <form className="form" onSubmit={submit} noValidate>
          {error && (
            <p className="toast error" role="alert">
              <span className="phone-only">
                <Icon name="info" />
              </span>
              {error}
            </p>
          )}
          <label className="field">
            Nombre completo
            <input autoComplete="name" aria-invalid={!!errors.displayName} {...register('displayName', { required: 'Ingresa tu nombre.', validate: (value) => textBetween2And60(value) || FIELD_MESSAGES.displayName })} />
            {errors.displayName && <span className="field-error">{errors.displayName.message}</span>}
          </label>
          <div className="form-row">
            <label className="field">
              Correo electrónico
              <input
                type="email"
                autoComplete="email"
                aria-invalid={!!errors.email}
                {...register('email', {
                  required: 'Ingresa tu correo.',
                  maxLength: { value: 254, message: 'Revisa el formato del correo.' },
                  pattern: { value: /^[^\s@]+@[^\s@]+\.[^\s@]+$/, message: 'Revisa el formato del correo.' },
                })}
              />
              {errors.email && <span className="field-error">{errors.email.message}</span>}
            </label>
            <label className="field">
              Ciudad
              <input
                autoComplete="address-level2"
                aria-invalid={!!errors.city}
                {...register('city', { validate: (value) => textBetween2And60(value) || FIELD_MESSAGES.city })}
              />
              {errors.city && <span className="field-error">{errors.city.message}</span>}
            </label>
          </div>
          <div className="form-row">
            <label className="field">
              Contraseña
              <input
                type="password"
                autoComplete="new-password"
                aria-invalid={!!errors.password}
                {...register('password', {
                  minLength: { value: 8, message: 'Mínimo 8 caracteres.' },
                  required: 'Mínimo 8 caracteres.',
                  validate: (value) => fitsBcrypt(value) || 'La contraseña es demasiado larga.',
                })}
              />
              {errors.password && <span className="field-error">{errors.password.message}</span>}
            </label>
            <label className="field">
              Repite la contraseña
              <input
                type="password"
                autoComplete="new-password"
                aria-invalid={!!errors.confirm}
                {...register('confirm', { validate: (value) => value === getValues('password') || 'Las contraseñas no coinciden.' })}
              />
              {errors.confirm && <span className="field-error">{errors.confirm.message}</span>}
            </label>
          </div>
          <fieldset className="card-box">
            <legend>Tarjeta para pujar</legend>
            {isDemo ? (
              <>
                <div className="secure-field">Número de tarjeta · MM/AA · CVC</div>
                <p className="hint">
                  En el producto real estos campos los muestra el proveedor de pagos (Stripe) y la tarjeta nunca toca nuestros
                  servidores. En el prototipo la verificación es simulada.
                </p>
              </>
            ) : (
              <p className="hint">
                La registras después, en Cuenta. Stripe recibe los datos de la tarjeta: nunca llegan a nuestros servidores.
              </p>
            )}
          </fieldset>
          <label className="check">
            <input type="checkbox" {...register('terms', { required: 'Debes aceptar los términos.' })} />
            Acepto los términos y la penalización del 10 % si me retiro después de ganar.
          </label>
          {errors.terms && <span className="field-error">{errors.terms.message}</span>}
          <button className="btn btn-primary btn-block" type="submit" disabled={signUp.isPending}>
            {signUp.isPending ? 'Creando cuenta…' : 'Crear cuenta'}
          </button>
        </form>
        <p className="muted auth-link">
          ¿Ya tienes cuenta? <Link to="/ingresar" state={state}>Ingresar</Link>
        </p>
      </section>
    </div>
  );
}
