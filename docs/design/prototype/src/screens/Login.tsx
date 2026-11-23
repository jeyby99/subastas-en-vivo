import type { FormEvent } from 'react';
import { href, navigate } from '../router';

export function Login() {
  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    navigate(href.auctions);
  };

  return (
    <section className="auth">
      <h1>Ingresar</h1>
      <p className="muted">Puja en vivo desde tu celular, tablet o computadora.</p>
      <form className="form" onSubmit={onSubmit}>
        <label>
          Correo electrónico
          <input type="email" placeholder="tu@correo.com" autoComplete="email" />
        </label>
        <label>
          Contraseña
          <input type="password" placeholder="Mínimo 8 caracteres" autoComplete="current-password" />
        </label>
        <button className="btn primary" type="submit">
          Ingresar
        </button>
      </form>
      <p className="muted center">
        ¿No tienes cuenta? <a href={href.signup}>Crear cuenta</a>
      </p>
    </section>
  );
}
