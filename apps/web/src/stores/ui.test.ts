import { afterEach, describe, expect, it } from 'vitest';
import { UI_KEY, useUiStore } from './ui';

afterEach(() => {
  window.localStorage.clear();
  useUiStore.setState({ theme: 'system' });
});

describe('ui store (GPW-135)', () => {
  it('follows the system theme until the user picks one', () => {
    expect(useUiStore.getState().theme).toBe('system');
  });

  it('keeps the chosen theme after a reload', async () => {
    useUiStore.getState().setTheme('dark');
    expect(JSON.parse(window.localStorage.getItem(UI_KEY) ?? '{}').state.theme).toBe('dark');

    await useUiStore.persist.rehydrate();

    expect(useUiStore.getState().theme).toBe('dark');
  });

  it('falls back to the system theme when the stored value is unknown', async () => {
    window.localStorage.setItem(UI_KEY, JSON.stringify({ state: { theme: 'purple' }, version: 0 }));

    await useUiStore.persist.rehydrate();

    expect(useUiStore.getState().theme).toBe('system');
  });
});
