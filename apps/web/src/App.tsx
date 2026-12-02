import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router';
import { Layout } from './components/Layout';
import { SessionProvider } from './lib/session';
import { Account, HowItWorks, NotFound } from './pages/Account';
import { AuctionList } from './pages/AuctionList';
import { AuctionRoom } from './pages/AuctionRoom';
import { Login, SignUp } from './pages/Auth';
import { Sell, SellSuccess } from './pages/Sell';

const queryClient = new QueryClient({
  defaultOptions: { queries: { staleTime: 5_000, refetchOnWindowFocus: true } },
});

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <SessionProvider>
        <BrowserRouter>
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
        </BrowserRouter>
      </SessionProvider>
    </QueryClientProvider>
  );
}
