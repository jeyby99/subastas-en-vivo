import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router';
import { isApiError } from '../api';
import { DEMO_BUYER_EMAIL, DEMO_PASSWORD, DEMO_SELLER_EMAIL } from '../api/mock/seed';
import { ProductThumb } from '../components/AuctionCard';
import { Icon } from '../components/Icon';
import { useSession } from '../lib/session';

function useRedirectBack() {
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/subastas';
  return () => navigate(from, { replace: true });
}

function Promo() {
  return (
    <section className="auth-promo">
      <Icon name="gavel" size={28} />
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
  const back = useRedirectBack();
  const [error, setError] = useState<string | null>(null);
  const { register, handleSubmit, setValue, formState } = useForm<{ email: string; password: string }>();

  const submit = handleSubmit(async ({ email, password }) => {
    setError(null);
    try {
      await login(email, password);
      back();
    } catch (caught) {
      setError(isApiError(caught) ? caught.message : 'No pudimos iniciar sesión.');
    }
  });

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
          <button className="btn btn-primary btn-block" type="submit" disabled={formState.isSubmitting}>
            {formState.isSubmitting ? 'Ingresando…' : 'Ingresar'}
          </button>
        </form>
        <p className="muted" style={{ textAlign: 'center', marginTop: 16 }}>
          <Link to="/crear-cuenta">Crear una cuenta</Link>
        </p>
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
  const back = useRedirectBack();
  const [error, setError] = useState<string | null>(null);
  const { register, handleSubmit, getValues, formState } = useForm<SignUpForm>({ defaultValues: { city: 'Quito' } });
  const errors = formState.errors;

  const submit = handleSubmit(async ({ displayName, email, city, password }) => {
    setError(null);
    try {
      await session.register({ displayName, email, city, password });
      back();
    } catch (caught) {
      setError(isApiError(caught) ? caught.message : 'No pudimos crear tu cuenta.');
    }
  });

  return (
    <div className="auth">
      <Promo />
      <section className="panel">
        <h1>Crear cuenta</h1>
        <p className="muted">Solo puja quien tiene una tarjeta verificada. No cobramos nada hasta que ganes.</p>
        <form className="form" onSubmit={submit} noValidate>
          {error && (
            <p className="toast error" role="alert">
              {error}
            </p>
          )}
          <label className="field">
            Nombre completo
            <input autoComplete="name" aria-invalid={!!errors.displayName} {...register('displayName', { required: 'Ingresa tu nombre.' })} />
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
                  pattern: { value: /^[^\s@]+@[^\s@]+\.[^\s@]+$/, message: 'Revisa el formato del correo.' },
                })}
              />
              {errors.email && <span className="field-error">{errors.email.message}</span>}
            </label>
            <label className="field">
              Ciudad
              <input autoComplete="address-level2" {...register('city')} />
            </label>
          </div>
          <div className="form-row">
            <label className="field">
              Contraseña
              <input
                type="password"
                autoComplete="new-password"
                aria-invalid={!!errors.password}
                {...register('password', { minLength: { value: 8, message: 'Mínimo 8 caracteres.' }, required: 'Mínimo 8 caracteres.' })}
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
            <div className="secure-field">Número de tarjeta · MM/AA · CVC</div>
            <p className="hint">
              En el producto real estos campos los muestra el proveedor de pagos (Stripe) y la tarjeta nunca toca nuestros
              servidores. En el prototipo la verificación es simulada.
            </p>
          </fieldset>
          <label className="check">
            <input type="checkbox" {...register('terms', { required: 'Debes aceptar los términos.' })} />
            Acepto los términos y la penalización del 10 % si me retiro después de ganar.
          </label>
          {errors.terms && <span className="field-error">{errors.terms.message}</span>}
          <button className="btn btn-primary btn-block" type="submit" disabled={formState.isSubmitting}>
            {formState.isSubmitting ? 'Creando cuenta…' : 'Crear cuenta'}
          </button>
        </form>
        <p className="muted" style={{ textAlign: 'center', marginTop: 16 }}>
          ¿Ya tienes cuenta? <Link to="/ingresar">Ingresar</Link>
        </p>
      </section>
    </div>
  );
}
