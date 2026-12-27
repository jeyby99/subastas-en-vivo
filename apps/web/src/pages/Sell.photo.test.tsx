import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Sell } from './Sell';

const mocks = vi.hoisted(() => ({ isDemo: false, shrinkPhoto: vi.fn() }));

vi.mock('../api', async (original) => ({
  ...(await original<typeof import('../api')>()),
  get isDemo() {
    return mocks.isDemo;
  },
}));
vi.mock('../lib/image', () => ({ shrinkPhoto: mocks.shrinkPhoto }));
vi.mock('../lib/session', () => ({
  useSession: () => ({ user: { id: 'u1', displayName: 'Seller', city: 'Quito' }, token: 'jwt', ready: true }),
}));

const NOTICE = 'los compradores todavía no verán esta foto';
const result = (name: string) => ({ url: `data:image/jpeg;base64,${name}`, engine: 'wasm', width: 4, height: 3, bytes: 9 });

describe('the photo of the publish form (GPW-155)', () => {
  let root: Root;
  let container: HTMLDivElement;

  beforeEach(async () => {
    mocks.isDemo = false;
    mocks.shrinkPhoto.mockReset().mockResolvedValue(result('AAAA'));
    container = document.createElement('div');
    root = createRoot(container);
  });
  afterEach(() => act(async () => root.unmount()));

  const open = () =>
    act(async () =>
      root.render(
        <QueryClientProvider client={new QueryClient()}>
          <MemoryRouter>
            <Sell />
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    );

  const choose = (name = 'photo.jpg') =>
    act(async () => {
      const input = container.querySelector<HTMLInputElement>('input[type=file]')!;
      Object.defineProperty(input, 'files', { configurable: true, value: [new File(['x'], name, { type: 'image/jpeg' })] });
      input.dispatchEvent(new Event('change', { bubbles: true }));
    });

  const shown = () => container.querySelector<HTMLImageElement>('.upload img')?.getAttribute('src');
  const publish = () => container.querySelector<HTMLButtonElement>('button[type=submit]')!;

  it('says that buyers will not see it while the API cannot save photos', async () => {
    await open();
    expect(container.textContent).not.toContain(NOTICE);
    await choose();
    expect(shown()).toContain('AAAA');
    expect(container.querySelector('[role=status]')?.textContent).toContain(NOTICE);
  });

  it('does not say it with the sample data, which do keep the photo', async () => {
    mocks.isDemo = true;
    await open();
    await choose();
    expect(shown()).toContain('AAAA');
    expect(container.textContent).not.toContain(NOTICE);
  });

  it('explains a file that cannot be read and keeps the rest of the form', async () => {
    mocks.shrinkPhoto.mockRejectedValue(new Error('broken'));
    await open();
    const title = container.querySelector<HTMLInputElement>('input[name=title]')!;
    title.value = 'Acoustic guitar';
    await choose();
    expect(container.querySelector('[role=alert]')?.textContent).toContain('No pudimos leer esa imagen');
    expect(title.value).toBe('Acoustic guitar');
    expect(publish().disabled).toBe(false);
  });

  it('waits for the photo, and keeps the last one chosen when they end in another order', async () => {
    const ends: Array<(photo: unknown) => void> = [];
    mocks.shrinkPhoto.mockImplementation(() => new Promise((resolve) => ends.push(resolve)));
    await open();
    await choose('first.jpg');
    await choose('second.jpg');
    expect(container.textContent).toContain('Preparando la foto…');
    expect(publish().disabled).toBe(true);

    await act(async () => ends[1](result('SECOND')));
    await act(async () => ends[0](result('FIRST')));
    expect(shown()).toContain('SECOND');
    expect(publish().disabled).toBe(false);
  });
});
