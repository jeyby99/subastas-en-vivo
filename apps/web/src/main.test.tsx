import { afterEach, describe, expect, it, vi } from 'vitest';

const { render, createRoot, initMonitoring, rootOptions } = vi.hoisted(() => {
  const render = vi.fn();
  const rootOptions = { onUncaughtError: vi.fn(), onCaughtError: vi.fn() };
  return {
    render,
    rootOptions,
    createRoot: vi.fn(() => ({ render })),
    initMonitoring: vi.fn(() => false),
  };
});
vi.mock('react-dom/client', () => ({ createRoot }));
vi.mock('./App', () => ({ App: () => null }));
vi.mock('./monitoring', () => ({
  initMonitoring,
  monitoringRootOptions: (enabled: boolean) => (enabled ? rootOptions : {}),
}));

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

describe('error monitoring (GPW-142)', () => {
  afterEach(() => {
    vi.resetModules();
    createRoot.mockClear();
    initMonitoring.mockReset().mockReturnValue(false);
  });

  it('starts monitoring before the app and reports React errors when it is on', async () => {
    initMonitoring.mockReturnValue(true);
    document.body.innerHTML = '<div id="root"></div>';

    await import('./main');

    expect(initMonitoring).toHaveBeenCalledOnce();
    expect(createRoot).toHaveBeenCalledWith(document.getElementById('root'), rootOptions);
    expect(initMonitoring.mock.invocationCallOrder[0]).toBeLessThan(createRoot.mock.invocationCallOrder[0]);
  });

  it('keeps the React defaults when monitoring is off', async () => {
    document.body.innerHTML = '<div id="root"></div>';

    await import('./main');

    expect(createRoot).toHaveBeenCalledWith(document.getElementById('root'), {});
  });
});
