import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { applyTheme, startThemeSync } from '../lib/theme';
import { UI_KEY, useUiStore } from '../stores/ui';
import { ThemeToggle } from './ThemeToggle';

let root: Root;
let container: HTMLDivElement;
let stopSync: () => void;
let systemDark = false;
const systemListeners = new Set<() => void>();

/** jsdom has no matchMedia: a fake whose answer the test controls. */
function fakeMatchMedia(query: string): MediaQueryList {
  return {
    get matches() {
      return query === '(prefers-color-scheme: dark)' && systemDark;
    },
    media: query,
    addEventListener: (_: string, listener: () => void) => systemListeners.add(listener),
    removeEventListener: (_: string, listener: () => void) => systemListeners.delete(listener),
  } as unknown as MediaQueryList;
}

function setSystemDark(dark: boolean) {
  systemDark = dark;
  act(() => systemListeners.forEach((listener) => listener()));
}

const button = () => container.querySelector('button')!;

function mount() {
  act(() => root.render(<ThemeToggle />));
}

beforeEach(() => {
  systemDark = false;
  vi.stubGlobal('matchMedia', fakeMatchMedia);
  stopSync = startThemeSync();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
  stopSync();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  window.localStorage.clear();
  useUiStore.setState({ theme: 'system' });
  applyTheme('system');
});

describe('ThemeToggle (GPW-143)', () => {
  it('offers dark mode while the light theme is shown', () => {
    mount();
    expect(button().getAttribute('aria-label')).toBe('Activar modo oscuro');
  });

  it('switches to dark, keeps the choice and offers light mode back', () => {
    mount();
    act(() => button().click());

    expect(useUiStore.getState().theme).toBe('dark');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(JSON.parse(window.localStorage.getItem(UI_KEY) ?? '{}').state.theme).toBe('dark');
    expect(button().getAttribute('aria-label')).toBe('Activar modo claro');

    act(() => button().click());
    expect(useUiStore.getState().theme).toBe('light');
    expect(button().getAttribute('aria-label')).toBe('Activar modo oscuro');
  });

  it('starts from the system theme when nothing was chosen', () => {
    systemDark = true;
    mount();
    expect(button().getAttribute('aria-label')).toBe('Activar modo claro');

    act(() => button().click());
    expect(useUiStore.getState().theme).toBe('light');
  });

  it('follows a system change while nothing was chosen', () => {
    mount();
    setSystemDark(true);
    expect(button().getAttribute('aria-label')).toBe('Activar modo claro');
  });

  it('switches the theme even when the browser refuses to store it', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('Blocked', 'SecurityError');
    });
    mount();

    expect(() => act(() => button().click())).not.toThrow();
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(button().getAttribute('aria-label')).toBe('Activar modo claro');
  });
});
