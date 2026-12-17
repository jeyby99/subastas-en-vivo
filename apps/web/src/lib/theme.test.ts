import { afterEach, describe, expect, it } from 'vitest';
import { useUiStore } from '../stores/ui';
import { applyTheme, startThemeSync } from './theme';

const html = document.documentElement;

afterEach(() => {
  window.localStorage.clear();
  useUiStore.setState({ theme: 'system' });
  applyTheme('system');
});

describe('theme on <html> (GPW-143)', () => {
  it('marks a chosen theme and its color scheme', () => {
    applyTheme('dark');
    expect(html.dataset.theme).toBe('dark');
    expect(html.style.colorScheme).toBe('dark');
  });

  it('leaves the system theme to CSS', () => {
    applyTheme('light');
    applyTheme('system');
    expect(html.hasAttribute('data-theme')).toBe(false);
    expect(html.style.colorScheme).toBe('');
  });

  it('follows the store from start to stop', () => {
    useUiStore.setState({ theme: 'light' });
    const stop = startThemeSync();
    expect(html.dataset.theme).toBe('light');

    useUiStore.getState().setTheme('dark');
    expect(html.dataset.theme).toBe('dark');

    stop();
    useUiStore.getState().setTheme('light');
    expect(html.dataset.theme).toBe('dark');
  });
});
