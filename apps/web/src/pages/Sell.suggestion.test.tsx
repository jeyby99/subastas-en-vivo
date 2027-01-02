import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Sell } from './Sell';

const mocks = vi.hoisted(() => ({ isDemo: false, suggestText: vi.fn(), shrinkPhoto: vi.fn(), jpegToSend: vi.fn() }));
vi.mock('../api', async (original) => {
  const actual = await original<typeof import('../api')>();
  return {
    ...actual,
    get isDemo() {
      return mocks.isDemo;
    },
    api: { ...actual.api, suggestText: mocks.suggestText },
  };
});
vi.mock('../lib/image', () => ({ shrinkPhoto: mocks.shrinkPhoto, jpegToSend: mocks.jpegToSend }));
vi.mock('../lib/session', () => ({
  useSession: () => ({ user: { id: 'u1', displayName: 'Seller', city: 'Quito' }, token: 'jwt', ready: true }),
}));

const suggestion = { title: 'Guitarra acústica', description: 'Cuerpo de madera clara.' };
const jpeg = new Blob(['x'], { type: 'image/jpeg' });

describe('the suggestion of a text from the photo (GPW-152)', () => {
  let root: Root;
  let container: HTMLDivElement;

  beforeEach(() => {
    mocks.isDemo = false;
    mocks.suggestText.mockReset().mockResolvedValue(suggestion);
    mocks.jpegToSend.mockReset().mockResolvedValue(jpeg);
    mocks.shrinkPhoto.mockReset().mockImplementation(async (file: File) => ({ url: `data:image/jpeg;base64,${file.name}`, engine: 'wasm' }));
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
  const choose = (name = 'AAAA') =>
    act(async () => {
      const input = container.querySelector<HTMLInputElement>('input[type=file]')!;
      Object.defineProperty(input, 'files', { configurable: true, value: [new File(['x'], name, { type: 'image/jpeg' })] });
      input.dispatchEvent(new Event('change', { bubbles: true }));
    });
  const title = () => container.querySelector<HTMLInputElement>('input[name=title]')!;
  const description = () => container.querySelector<HTMLTextAreaElement>('textarea[name=description]')!;
  const write = (field: HTMLInputElement | HTMLTextAreaElement, text: string) =>
    act(async () => {
      Object.getOwnPropertyDescriptor(Object.getPrototypeOf(field), 'value')!.set!.call(field, text);
      field.dispatchEvent(new Event('input', { bubbles: true }));
    });
  const button = () => container.querySelector<HTMLButtonElement>('.suggestion button')!;
  // The library reports the state of the request in a timer, so what follows a request is waited for.
  const ask = async () => {
    await vi.waitFor(() => expect(button().disabled).toBe(false));
    await act(async () => button().click());
  };
  const note = (role: 'status' | 'alert', text: RegExp) =>
    vi.waitFor(() => expect(container.querySelector(`.suggestion [role=${role}]`)?.textContent).toMatch(text));
  const publish = () => container.querySelector<HTMLButtonElement>('button[type=submit]')!;

  it('fills the title and the description, and says that an AI wrote them', async () => {
    await open();
    await choose();
    await ask();

    await note('status', /IA.*Revísalo antes de publicar/);
    expect(mocks.jpegToSend).toHaveBeenCalledWith('data:image/jpeg;base64,AAAA');
    expect(mocks.suggestText).toHaveBeenCalledWith('jwt', jpeg);
    expect(title().value).toBe(suggestion.title);
    expect(description().value).toBe(suggestion.description);
  });

  it('says before the click that the photo goes to Google', async () => {
    await open();

    const notice = container.querySelector(`#${button().getAttribute('aria-describedby')}`);
    expect(button().textContent).toBe('Sugerir con IA');
    expect(notice?.textContent).toContain('La foto se envía a Google');
  });

  it('says that nothing is sent with the sample data', async () => {
    mocks.isDemo = true;
    await open();

    expect(container.querySelector('.suggestion')?.textContent).toContain('no se envía');
    expect(container.querySelector('.suggestion')?.textContent).not.toContain('Google');
  });

  it('needs a photo, and a field to fill', async () => {
    await open();
    expect(button().disabled).toBe(true);

    await choose();
    expect(button().disabled).toBe(false);

    await write(title(), 'Mi guitarra');
    expect(button().disabled).toBe(false);
    await write(description(), 'La uso desde 2019.');
    expect(button().disabled).toBe(true);
    expect(container.querySelector('.suggestion')?.textContent).toContain('Deja vacío el título o la descripción');
  });

  it('never replaces what the seller wrote, not even while the answer was coming', async () => {
    let answer: (value: unknown) => void = () => undefined;
    mocks.suggestText.mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));
    await open();
    await choose();
    await write(title(), 'Mi guitarra');
    await ask();
    await vi.waitFor(() => expect(button().textContent).toBe('Mirando la foto…'));
    expect(button().disabled).toBe(true);
    expect(publish().disabled).toBe(false);

    await write(description(), 'La uso desde 2019.');
    await act(async () => answer(suggestion));
    await note('status', /No cambiamos nada/);
    expect(title().value).toBe('Mi guitarra');
    expect(description().value).toBe('La uso desde 2019.');
  });

  it('replaces a suggestion that the seller did not touch', async () => {
    await open();
    await choose();
    await ask();
    await note('status', /IA/);
    await write(description(), `${suggestion.description} Incluye funda.`);
    mocks.suggestText.mockResolvedValueOnce({ title: 'Guitarra clásica', description: 'Otra.' });
    await choose('BBBB');
    await ask();

    await vi.waitFor(() => expect(title().value).toBe('Guitarra clásica'));
    expect(description().value).toBe(`${suggestion.description} Incluye funda.`);
  });

  it('ignores the answer about a photo that is not in the form any more', async () => {
    let answer: (value: unknown) => void = () => undefined;
    mocks.suggestText.mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));
    await open();
    await choose();
    await ask();
    await vi.waitFor(() => expect(mocks.suggestText).toHaveBeenCalled());
    await choose('BBBB');
    await act(async () => answer(suggestion));

    await vi.waitFor(() => expect(button().disabled).toBe(false));
    expect(title().value).toBe('');
    expect(container.querySelector('.suggestion [role]')).toBeNull();
  });

  it.each([
    ['the provider is off', () => mocks.suggestText.mockRejectedValue({ code: 'SUGGESTION_UNAVAILABLE', message: 'Sin sugerencias ahora.' }), 'Sin sugerencias ahora.'],
    ['there is no connection', () => mocks.suggestText.mockRejectedValue(new TypeError('Failed to fetch')), 'No pudimos sugerir un texto.'],
    ['the photo cannot be prepared', () => mocks.jpegToSend.mockRejectedValue(new Error('canvas')), 'No pudimos sugerir un texto.'],
  ])('explains it when %s, and the item can still be published', async (_, fail, message) => {
    fail();
    await open();
    await choose();
    await write(title(), 'Mi guitarra');
    await ask();

    await note('alert', new RegExp(`^${message} Puedes escribir el texto y publicar igual.$`));
    expect(title().value).toBe('Mi guitarra');
    expect(publish().disabled).toBe(false);
  });
});
