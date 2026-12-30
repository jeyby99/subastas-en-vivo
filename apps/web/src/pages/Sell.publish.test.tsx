import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Sell } from './Sell';

const { createAuction } = vi.hoisted(() => ({ createAuction: vi.fn() }));
vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return { ...actual, isDemo: false, api: { ...actual.api, createAuction } };
});
vi.mock('../lib/session', () => ({
  useSession: () => ({ user: { id: 'seller', displayName: 'Seller', city: 'Quito' }, token: 'test-token', ready: true }),
}));

describe('Publishing an auction (GPW-231)', () => {
  let root: Root;
  let container: HTMLDivElement;

  beforeEach(async () => {
    createAuction.mockReset();
    container = document.createElement('div');
    document.body.append(container);
    root = createRoot(container);
    await act(async () =>
      root.render(
        <QueryClientProvider client={new QueryClient()}>
          <MemoryRouter initialEntries={['/vender']}>
            <Routes>
              <Route path="/vender" element={<Sell />} />
              <Route path="/vender/publicada/:id" element={<h1>Publicada</h1>} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );
    const title = container.querySelector<HTMLInputElement>('input[name="title"]')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(title, 'Test bike');
      title.dispatchEvent(new Event('input', { bubbles: true }));
    });
  });

  afterEach(async () => {
    await act(async () => root.unmount());
    container.remove();
  });

  const button = () => container.querySelector<HTMLButtonElement>('form button[type="submit"]')!;

  it('sends one request for a double click, shows the error and then the published auction', async () => {
    let fail: (reason: unknown) => void = () => undefined;
    createAuction.mockReturnValueOnce(new Promise((_resolve, reject) => (fail = reject)));
    await act(async () => {
      button().click();
      button().click();
    });
    expect(createAuction).toHaveBeenCalledTimes(1);
    expect(button().disabled).toBe(true);
    expect(button().textContent).toBe('Publicando…');

    await act(async () => fail(new Error('502')));
    expect(container.querySelector('[role="alert"]')?.textContent).toBe('No pudimos publicar el artículo.');
    expect(button().disabled).toBe(false);

    createAuction.mockResolvedValueOnce({ id: 'auc-9' });
    await act(async () => button().click());
    await vi.waitFor(() => expect(container.querySelector('h1')?.textContent).toBe('Publicada'));
    // GPW-229: the try that failed may have been saved, so the retry sends the same Idempotency-Key.
    const [first, retry] = createAuction.mock.calls.map((call) => call[2]);
    expect(first).toBeTruthy();
    expect(retry).toBe(first);
  });
});
