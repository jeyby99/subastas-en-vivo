import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useOnline } from './connection';

const { watchConnection, stop } = vi.hoisted(() => ({ watchConnection: vi.fn(), stop: vi.fn() }));
vi.mock('../api', () => ({ api: { watchConnection } }));

describe('useOnline (GPW-78)', () => {
  let root: Root;
  let container: HTMLDivElement;
  let realtime: (up: boolean) => void;

  function Probe() {
    return <span>{useOnline() ? 'online' : 'offline'}</span>;
  }

  beforeEach(async () => {
    watchConnection.mockImplementation((listener: (up: boolean) => void) => {
      realtime = listener;
      return stop;
    });
    container = document.createElement('div');
    root = createRoot(container);
    await act(async () => root.render(<Probe />));
  });

  afterEach(() => {
    act(() => root.unmount());
    vi.clearAllMocks();
  });

  const fire = (type: 'online' | 'offline') => act(() => window.dispatchEvent(new Event(type)));

  it('starts online and goes offline as soon as the browser loses the network', () => {
    expect(container.textContent).toBe('online');

    fire('offline');
    expect(container.textContent).toBe('offline');

    fire('online');
    expect(container.textContent).toBe('online');
  });

  it('is offline while the realtime connection is down, even with a network', () => {
    act(() => realtime(false));
    expect(container.textContent).toBe('offline');

    act(() => realtime(true));
    expect(container.textContent).toBe('online');
  });

  it('stops listening when the screen goes away', () => {
    act(() => root.unmount());
    root = createRoot(container);

    expect(stop).toHaveBeenCalledTimes(1);
  });
});
