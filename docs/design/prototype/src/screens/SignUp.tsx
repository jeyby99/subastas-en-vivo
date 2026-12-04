import type { FormEvent } from 'react';
import { href, navigate } from '../router';

export function SignUp() {
  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    navigate(href.auctions);
  };

  return (
    <section className="auth">
      <h1>Crear cuenta</h1>
      <form className="form" onSubmit={onSubmit}>
        <label>
          Nombre completo
          <input type="text" placeholder="Nombre y apellido" autoComplete="name" />
        </label>
        <label>
          Correo electrónico
          <input type="email" placeholder="tu@correo.com" autoComplete="email" />
        </label>
        <label>
          Contraseña
          <input type="password" placeholder="Mínimo 8 caracteres" autoComplete="new-password" />
        </label>
        <label>
          Repite la contraseña
          <input type="password" autoComplete="new-password" />
        </label>

        <fieldset className="card-box">
          <legend>Tarjeta para pujar</legend>
          <p className="muted small">
            Solo puja quien tiene una tarjeta de crédito o débito verificada. No cobramos nada hasta que ganes.
          </p>
          <div className="secure-field" aria-label="Campos seguros del proveedor de pagos">
            Número de tarjeta · MM/AA · CVC
          </div>
          <p className="muted small">Los datos de la tarjeta los guarda el proveedor de pagos, no Subastas en vivo.</p>
        </fieldset>

        <label className="check">
          <input type="checkbox" /> Acepto los términos y la penalización del 10 % si me retiro después de ganar
        </label>
        <button className="btn primary" type="submit">
          Crear cuenta
        </button>
      </form>
      <p className="muted center">
        ¿Ya tienes cuenta? <a href={href.login}>Ingresar</a>
      </p>
    </section>
  );
}
