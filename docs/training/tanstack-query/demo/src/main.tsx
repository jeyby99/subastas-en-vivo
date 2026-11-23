import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ReactQueryDevtools } from '@tanstack/react-query-devtools';
import { App } from './App';
import './styles.css';

// One client holds the cache for the whole app.
const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 3000, // data younger than 3 s is "fresh" and is served from the cache without a request
      retry: 1,
    },
  },
});

createRoot(document.getElementById('root')!).render(
  <QueryClientProvider client={queryClient}>
    <App />
    <ReactQueryDevtools initialIsOpen={false} />
  </QueryClientProvider>,
);
