import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import { keys, useWatchAuction } from './queries';

const { watchAuction, stop } = vi.hoisted(() => {
  const stop = vi.fn();
  return { stop, watchAuction: vi.fn((_id: string, _onResync: () => void) => stop) };
});

vi.mock('../api', () => ({ api: { watchAuction }, isDemo: false }));

function Room({ id }: { id: string }) {
  useWatchAuction(id);
  return null;
}

describe('useWatchAuction', () => {
  it('watches the auction while mounted and reloads the auction and its bids on resync', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const container = document.createElement('div');
    const root = createRoot(container);

    await act(async () => root.render(<QueryClientProvider client={client}><Room id="a1" /></QueryClientProvider>));
    expect(watchAuction).toHaveBeenCalledWith('a1', expect.any(Function));

    watchAuction.mock.calls[0][1]();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: keys.auction('a1') });
    expect(keys.bids('a1').slice(0, 2)).toEqual([...keys.auction('a1')]);

    await act(async () => root.unmount());
    expect(stop).toHaveBeenCalledTimes(1);
  });
});
