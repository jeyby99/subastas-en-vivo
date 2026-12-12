import { afterEach, describe, expect, it, vi } from 'vitest';

const { render } = vi.hoisted(() => ({ render: vi.fn() }));
vi.mock('react-dom/client', () => ({ createRoot: () => ({ render }) }));
vi.mock('./App', () => ({ App: () => null }));

describe('production service worker registration', () => {
  afterEach(() => {
    vi.resetModules();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
    render.mockClear();
    Reflect.deleteProperty(navigator, 'serviceWorker');
  });

  it('registers the worker after the page loads in production', async () => {
    vi.stubEnv('PROD', true);
    const register = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: { register } });
    document.body.innerHTML = '<div id="root"></div>';

    await import('./main');
    window.dispatchEvent(new Event('load'));
    await Promise.resolve();

    expect(register).toHaveBeenCalledWith('/sw.js');
    expect(render).toHaveBeenCalledOnce();
  });

  it('reports registration failures without preventing app startup', async () => {
    vi.stubEnv('PROD', true);
    const error = new Error('registration failed');
    const register = vi.fn().mockRejectedValue(error);
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: { register } });
    document.body.innerHTML = '<div id="root"></div>';

    await import('./main');
    window.dispatchEvent(new Event('load'));
    await Promise.resolve();
    await Promise.resolve();

    expect(warn).toHaveBeenCalledWith('Service worker registration failed.', error);
    expect(render).toHaveBeenCalled();
  });
});
