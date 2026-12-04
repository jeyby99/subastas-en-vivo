import { useState, type FormEvent } from 'react';
import { categories } from '../data';
import { href } from '../router';

export function Sell() {
  const [published, setPublished] = useState(false);

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    setPublished(true);
  };

  if (published) {
    return (
      <section className="auth">
        <h1>¡Producto publicado!</h1>
        <p className="muted">Tu subasta aparecerá en la lista cuando un administrador la apruebe.</p>
        <a className="btn primary" href={href.auctions}>
          Ver subastas
        </a>
      </section>
    );
  }

  return (
    <section className="sell">
      <h1>Publicar un producto</h1>
      <form className="form" onSubmit={onSubmit}>
        <div className="upload" role="button" tabIndex={0}>
          Agregar fotos (hasta 5)
        </div>
        <label>
          Título
          <input type="text" placeholder="Ej.: Guitarra acústica" />
        </label>
        <label>
          Descripción
          <textarea rows={4} placeholder="Estado, accesorios, detalles importantes" />
        </label>
        <label>
          Categoría
          <select defaultValue="">
            <option value="" disabled>
              Elige una categoría
            </option>
            {categories
              .filter((name) => name !== 'Todas')
              .map((name) => (
                <option key={name}>{name}</option>
              ))}
          </select>
        </label>
        <div className="row">
          <label>
            Precio inicial (USD)
            <input type="number" min={1} placeholder="100" />
          </label>
          <label>
            Cierre
            <input type="datetime-local" />
          </label>
        </div>
        <p className="muted small">Cada puja debe subir al menos $5. El servidor cierra la subasta a la hora indicada.</p>
        <button className="btn primary" type="submit">
          Publicar
        </button>
      </form>
    </section>
  );
}
