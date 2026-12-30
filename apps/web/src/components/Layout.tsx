import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate, useNavigationType, useSearchParams } from 'react-router';
import { isDemo } from '../api';
import { initials } from '../lib/format';
import { useRealtime } from '../lib/queries';
import { useSession } from '../lib/session';
import { isQa, versionLabel } from '../lib/version';
import { Icon } from './Icon';
import { ThemeToggle } from './ThemeToggle';

/** On phones these screens show their own title in the header, with a way back, instead of the brand (GPW-232). */
function phoneTitle(pathname: string, from: string | undefined): { title: string; back?: string } | null {
  if (pathname.startsWith('/vender/publicada/')) return { title: 'Artículo publicado' };
  switch (pathname.replace(/\/$/, '')) {
    case '/vender':
      return { title: 'Vender un artículo', back: '/subastas' };
    case '/ingresar':
      // Back to the auction that asked to sign in. Other origins need a session, so they would only return here.
      return { title: 'Ingresar', back: from?.startsWith('/subastas/') ? from : '/subastas' };
    case '/crear-cuenta':
      return { title: 'Crear cuenta', back: '/ingresar' };
    case '/cuenta':
      return { title: 'Mi cuenta' };
    case '/cuenta/tarjeta':
      return { title: 'Tu tarjeta', back: '/cuenta' };
    default:
      return null;
  }
}

/** Large text makes the bottom navigation taller, so what is fixed above it follows its real height (GPW-232). */
function useTabbarHeight() {
  const tabbar = useRef<HTMLElement>(null);
  useEffect(() => {
    const element = tabbar.current;
    if (!element || typeof ResizeObserver === 'undefined') return undefined;
    const root = document.documentElement;
    const observer = new ResizeObserver(() => {
      // 0 while it is hidden: from tablet up, or with the keyboard open.
      const { height } = element.getBoundingClientRect();
      if (height > 0) root.style.setProperty('--tabbar-height', `${height}px`);
    });
    observer.observe(element);
    return () => {
      observer.disconnect();
      root.style.removeProperty('--tabbar-height');
    };
  }, []);
  return tabbar;
}

/** A new screen starts at the top, where the QA strip is. Going back keeps the place where the person was. */
function useStartAtTop(pathname: string) {
  const navigation = useNavigationType();
  const shown = useRef(pathname);
  useEffect(() => {
    if (shown.current === pathname) return; // only the search or a filter changed
    shown.current = pathname;
    if (navigation !== 'POP') window.scrollTo(0, 0);
  }, [pathname, navigation]);
}

/** Organisms / Nav Bar (Mobile Top + Mobile Tabs, Tablet, Desktop). */
export function Layout() {
  useRealtime();
  const { user } = useSession();
  const navigate = useNavigate();
  const location = useLocation();
  useStartAtTop(location.pathname);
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
      <Icon name="search" />
      <input id={id} name="q" type="search" placeholder="Buscar subastas" defaultValue={query} key={query} />
    </form>
  );

  const tabbar = useTabbarHeight();
  const screen = phoneTitle(location.pathname, (location.state as { from?: string } | null)?.from);
  const onAccount = ['/cuenta', '/cuenta/tarjeta', '/ingresar', '/crear-cuenta'].includes(location.pathname);
  const onAuctions = location.pathname === '/' || location.pathname.startsWith('/subastas');

  return (
    <div className="app">
      {isQa() && (
        <div className="qa-bar" role="region" aria-label="Aviso del entorno">
          QA · Entorno de pruebas
        </div>
      )}
      {isDemo && (
        <div className="demo-bar" role="region" aria-label="Aviso del prototipo">
          Prototipo Sprint 1: datos de ejemplo guardados en este navegador. Abre dos pestañas para ver las pujas en vivo.
        </div>
      )}
      <header className="navbar">
        <div className="navbar-inner">
          {screen && (
            <div className="screen-title phone-only">
              {screen.back && (
                <Link className="back" to={screen.back} state={location.state} aria-label="Volver">
                  <Icon name="arrowLeft" size={22} />
                </Link>
              )}
              {/* The heading of the page already says it to a screen reader. */}
              <span aria-hidden="true">{screen.title}</span>
            </div>
          )}
          <Link className={screen ? 'brand wide-only' : 'brand'} to="/">
            <img src="/icon.svg" alt="" width={32} height={32} />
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
          {!screen && (
            <button
              className="navbar-icon"
              type="button"
              aria-label="Buscar"
              aria-expanded={searchOpen}
              onClick={() => setSearchOpen((open) => !open)}
            >
              <Icon name="search" size={20} />
            </button>
          )}
        </div>
        {searchOpen && !screen && <div className="mobile-search">{searchField('search-mobile')}</div>}
      </header>

      <main>
        <Outlet />
      </main>

      <footer className="app-footer">{versionLabel()}</footer>

      <nav className="tabbar" ref={tabbar} aria-label="Navegación inferior">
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
        <Link to={user ? '/cuenta' : '/ingresar'} aria-current={onAccount ? 'page' : undefined}>
          <Icon name="user" size={22} />
          Cuenta
        </Link>
      </nav>
    </div>
  );
}
