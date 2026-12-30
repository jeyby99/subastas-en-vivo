import { lazy, Suspense } from 'react';
import { QueryClient } from '@tanstack/react-query';
import { PersistQueryClientProvider } from '@tanstack/react-query-persist-client';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { Layout } from './components/Layout';
import { catalogPersistence } from './lib/catalogCache';
import { retryLoad } from './lib/loadError';

const Account = lazy(() => import('./pages/Account').then((page) => ({ default: page.Account })));
const Card = lazy(() => import('./pages/Card').then((page) => ({ default: page.Card })));
const HowItWorks = lazy(() => import('./pages/Account').then((page) => ({ default: page.HowItWorks })));
const NotFound = lazy(() => import('./pages/Account').then((page) => ({ default: page.NotFound })));
const AuctionList = lazy(() => import('./pages/AuctionList').then((page) => ({ default: page.AuctionList })));
const AuctionRoom = lazy(() => import('./pages/AuctionRoom').then((page) => ({ default: page.AuctionRoom })));
const Login = lazy(() => import('./pages/Auth').then((page) => ({ default: page.Login })));
const SignUp = lazy(() => import('./pages/Auth').then((page) => ({ default: page.SignUp })));
const Sell = lazy(() => import('./pages/Sell').then((page) => ({ default: page.Sell })));
const SellSuccess = lazy(() => import('./pages/Sell').then((page) => ({ default: page.SellSuccess })));

// Only with `npm run dev`. Its styles are inline and our policy blocks them in every build (csp.ts), so
// QA has no Devtools, and no build carries them.
const Devtools = import.meta.env.DEV
  ? lazy(() => import('@tanstack/react-query-devtools').then((tools) => ({ default: tools.ReactQueryDevtools })))
  : null;

const queryClient = new QueryClient({
  defaultOptions: { queries: { staleTime: 5_000, refetchOnWindowFocus: true, retry: retryLoad } },
});
const persistOptions = catalogPersistence();

export function App() {
  return (
    <PersistQueryClientProvider client={queryClient} persistOptions={persistOptions}>
      <BrowserRouter>
        <Suspense fallback={<p role="status">Cargando…</p>}>
          <Routes>
            <Route element={<Layout />}>
              <Route
                index
                element={
                  <>
                    <Navigate to="/subastas" replace />
                    {/* As tall as the screen: without it the footer shows here and jumps when the auctions arrive (GPW-233). */}
                    <p className="muted page-loading" role="status">
                      Cargando…
                    </p>
                  </>
                }
              />
              <Route path="subastas" element={<AuctionList />} />
              <Route path="subastas/:id" element={<AuctionRoom />} />
              <Route path="ingresar" element={<Login />} />
              <Route path="crear-cuenta" element={<SignUp />} />
              <Route path="vender" element={<Sell />} />
              <Route path="vender/publicada/:id" element={<SellSuccess />} />
              <Route path="cuenta" element={<Account />} />
              <Route path="cuenta/tarjeta" element={<Card />} />
              <Route path="como-funciona" element={<HowItWorks />} />
              <Route path="*" element={<NotFound />} />
            </Route>
          </Routes>
        </Suspense>
      </BrowserRouter>
      {Devtools && (
        <Suspense fallback={null}>
          <Devtools />
        </Suspense>
      )}
    </PersistQueryClientProvider>
  );
}
