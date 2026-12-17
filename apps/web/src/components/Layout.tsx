import { useState, type FormEvent } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate, useSearchParams } from 'react-router';
import { isDemo } from '../api';
import { initials } from '../lib/format';
import { useRealtime } from '../lib/queries';
import { useSession } from '../lib/session';
import { versionLabel } from '../lib/version';
import { Icon } from './Icon';
import { ThemeToggle } from './ThemeToggle';

/** Organisms / Nav Bar (Mobile Top + Mobile Tabs, Tablet, Desktop). */
export function Layout() {
  useRealtime();
  const { user } = useSession();
  const navigate = useNavigate();
  const location = useLocation();
  const [params] = useSearchParams();
  const [searchOpen, setSearchOpen] = useState(false);
  const query = params.get('q') ?? '';

  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const value = new FormData(event.currentTarget).get('q')?.toString().trim() ?? '';
    navigate(value ? `/subastas?q=${encodeURIComponent(value)}` : '/subastas');
  };

  const searchField = (id: string) => (
    <form role="search" onSubmit={search}>
      <label className="sr-only" htmlFor={id}>
        Buscar subastas
      </label>
      <input id={id} name="q" type="search" placeholder="Buscar subastas" defaultValue={query} key={query} />
    </form>
  );

  const onAuctions = location.pathname === '/' || location.pathname.startsWith('/subastas');

  return (
    <div className="app">
      {isDemo && (
        <div className="demo-bar" role="region" aria-label="Aviso del prototipo">
          Prototipo Sprint 1: datos de ejemplo guardados en este navegador. Abre dos pestañas para ver las pujas en vivo.
        </div>
      )}
      <header className="navbar">
        <div className="navbar-inner">
          <Link className="brand" to="/">
            <Icon name="gavel" size={20} />
            Subastas en vivo
          </Link>
          <div className="navbar-search">{searchField('search-desktop')}</div>
          <nav className="navbar-links" aria-label="Principal">
            <NavLink to="/subastas" aria-current={onAuctions ? 'page' : undefined}>
              Subastas
            </NavLink>
            <NavLink to="/como-funciona">Cómo funciona</NavLink>
            <Link className="btn btn-gold btn-sm" to="/vender">
              Vender un artículo
            </Link>
            <Link to={user ? '/cuenta' : '/ingresar'}>
              {user ? (
                <>
                  <span className="avatar" aria-hidden="true">
                    {initials(user.displayName)}
                  </span>
                  <span className="sr-only">Mi cuenta</span>
                </>
              ) : (
                'Ingresar'
              )}
            </Link>
          </nav>
          <ThemeToggle />
          <button
            className="navbar-icon"
            type="button"
            aria-label="Buscar"
            aria-expanded={searchOpen}
            onClick={() => setSearchOpen((open) => !open)}
          >
            <Icon name="search" size={20} />
          </button>
        </div>
        {searchOpen && <div className="mobile-search">{searchField('search-mobile')}</div>}
      </header>

      <main>
        <Outlet />
      </main>

      <footer className="app-footer">{versionLabel()}</footer>

      <nav className="tabbar" aria-label="Navegación inferior">
        <NavLink to="/como-funciona">
          <Icon name="home" size={22} />
          Inicio
        </NavLink>
        <NavLink to="/subastas" aria-current={onAuctions ? 'page' : undefined}>
          <Icon name="gavel" size={22} />
          Subastas
        </NavLink>
        <NavLink to="/vender">
          <Icon name="plus" size={22} />
          Vender
        </NavLink>
        <NavLink to={user ? '/cuenta' : '/ingresar'}>
          <Icon name="user" size={22} />
          Cuenta
        </NavLink>
      </nav>
    </div>
  );
}
