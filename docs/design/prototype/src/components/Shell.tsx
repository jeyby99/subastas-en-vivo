import type { ReactNode } from 'react';
import { href, type Route } from '../router';

interface ShellProps {
  route: Route;
  children: ReactNode;
}

const navItems = [
  { label: 'Subastas', to: href.auctions, active: (r: Route) => r.name === 'auctions' || r.name === 'auction' },
  { label: 'Vender', to: href.sell, active: (r: Route) => r.name === 'sell' },
  { label: 'Mi cuenta', to: href.login, active: (r: Route) => r.name === 'login' || r.name === 'signup' },
];

// App frame: top bar on every size, bottom navigation on phones.
export function Shell({ route, children }: ShellProps) {
  return (
    <div className="shell">
      <header className="topbar">
        <a className="brand" href={href.auctions}>
          Subastas en vivo
        </a>
        <nav className="topnav" aria-label="Principal">
          {navItems.map((item) => (
            <a key={item.label} href={item.to} aria-current={item.active(route) ? 'page' : undefined}>
              {item.label}
            </a>
          ))}
        </nav>
      </header>

      <main className="content">{children}</main>

      <nav className="bottomnav" aria-label="Principal">
        {navItems.map((item) => (
          <a key={item.label} href={item.to} aria-current={item.active(route) ? 'page' : undefined}>
            {item.label}
          </a>
        ))}
      </nav>
    </div>
  );
}
