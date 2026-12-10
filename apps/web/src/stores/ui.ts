/**
 * UI preferences that several screens share (GPW-135). The browser owns them, so they live in
 * Zustand and persist in localStorage. GPW-143 adds the toggle and applies the theme.
 */
import { create } from 'zustand';
import { createJSONStorage, persist, type StateStorage } from 'zustand/middleware';

export const UI_KEY = 'live-auctions.ui';

export type Theme = 'system' | 'light' | 'dark';

const THEMES: readonly Theme[] = ['system', 'light', 'dark'];

/**
 * localStorage that never throws: in private mode or a locked-down WebView the browser may refuse
 * it, and the choice must still apply for this visit (GPW-143).
 */
const browserStorage: StateStorage = {
  getItem: (name) => {
    try {
      return window.localStorage.getItem(name);
    } catch {
      return null;
    }
  },
  setItem: (name, value) => {
    try {
      window.localStorage.setItem(name, value);
    } catch {
      // Kept in memory only.
    }
  },
  removeItem: (name) => {
    try {
      window.localStorage.removeItem(name);
    } catch {
      // Nothing stored to remove.
    }
  },
};

interface UiState {
  theme: Theme;
  setTheme(theme: Theme): void;
}

export const useUiStore = create<UiState>()(
  persist(
    (set) => ({
      theme: 'system',
      setTheme: (theme) => set({ theme }),
    }),
    {
      name: UI_KEY,
      storage: createJSONStorage(() => browserStorage),
      partialize: ({ theme }) => ({ theme }),
      // A value written by another version of the app, or by hand, must not break the screens.
      merge: (stored, current) => {
        const theme = (stored as Partial<UiState> | undefined)?.theme;
        return { ...current, theme: theme && THEMES.includes(theme) ? theme : 'system' };
      },
    },
  ),
);
