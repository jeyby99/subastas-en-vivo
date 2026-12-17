/**
 * The theme on screen (GPW-143). The choice lives in the ui store (GPW-135); this module mirrors it
 * onto <html> and resolves "system" with the browser's color scheme. With no choice, <html> has no
 * data-theme and tokens.css follows prefers-color-scheme on its own, so the first paint needs no script.
 */
import { useSyncExternalStore } from 'react';
import { useUiStore, type Theme } from '../stores/ui';

const DARK_QUERY = '(prefers-color-scheme: dark)';

export function applyTheme(theme: Theme, root: HTMLElement = document.documentElement): void {
  if (theme === 'system') {
    root.removeAttribute('data-theme');
    root.style.colorScheme = '';
  } else {
    root.setAttribute('data-theme', theme);
    root.style.colorScheme = theme;
  }
}

/** Applies the stored theme now and on every change; returns the function that stops it. */
export function startThemeSync(): () => void {
  applyTheme(useUiStore.getState().theme);
  return useUiStore.subscribe((state) => applyTheme(state.theme));
}

function subscribeToSystem(onChange: () => void): () => void {
  const query = window.matchMedia?.(DARK_QUERY);
  query?.addEventListener('change', onChange);
  return () => query?.removeEventListener('change', onChange);
}

const systemIsDark = () => window.matchMedia?.(DARK_QUERY).matches ?? false;

/** The theme the user sees, and the switch to the other one. */
export function useTheme(): { shown: 'light' | 'dark'; toggle(): void } {
  const theme = useUiStore((state) => state.theme);
  const setTheme = useUiStore((state) => state.setTheme);
  const systemDark = useSyncExternalStore(subscribeToSystem, systemIsDark, () => false);
  const shown = theme === 'system' ? (systemDark ? 'dark' : 'light') : theme;
  return { shown, toggle: () => setTheme(shown === 'dark' ? 'light' : 'dark') };
}
