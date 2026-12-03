import { lazy, Suspense } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { Layout } from './components/Layout';
import { SessionProvider } from './lib/session';

const Account = lazy(() => import('./pages/Account').then((page) => ({ default: page.Account })));
const HowItWorks = lazy(() => import('./pages/Account').then((page) => ({ default: page.HowItWorks })));
const NotFound = lazy(() => import('./pages/Account').then((page) => ({ default: page.NotFound })));
const AuctionList = lazy(() => import('./pages/AuctionList').then((page) => ({ default: page.AuctionList })));
const AuctionRoom = lazy(() => import('./pages/AuctionRoom').then((page) => ({ default: page.AuctionRoom })));
const Login = lazy(() => import('./pages/Auth').then((page) => ({ default: page.Login })));
const SignUp = lazy(() => import('./pages/Auth').then((page) => ({ default: page.SignUp })));
const Sell = lazy(() => import('./pages/Sell').then((page) => ({ default: page.Sell })));
const SellSuccess = lazy(() => import('./pages/Sell').then((page) => ({ default: page.SellSuccess })));

const queryClient = new QueryClient({
  defaultOptions: { queries: { staleTime: 5_000, refetchOnWindowFocus: true } },
});

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <SessionProvider>
        <BrowserRouter>
          <Suspense fallback={<p role="status">Cargando…</p>}>
            <Routes>
              <Route element={<Layout />}>
                <Route index element={<Navigate to="/subastas" replace />} />
                <Route path="subastas" element={<AuctionList />} />
                <Route path="subastas/:id" element={<AuctionRoom />} />
                <Route path="ingresar" element={<Login />} />
                <Route path="crear-cuenta" element={<SignUp />} />
                <Route path="vender" element={<Sell />} />
                <Route path="vender/publicada/:id" element={<SellSuccess />} />
                <Route path="cuenta" element={<Account />} />
                <Route path="como-funciona" element={<HowItWorks />} />
                <Route path="*" element={<NotFound />} />
              </Route>
            </Routes>
          </Suspense>
        </BrowserRouter>
      </SessionProvider>
    </QueryClientProvider>
  );
}
