# GPW-143 — Add a persistent dark mode and check WCAG 2.2 AA accessibility on the main screens

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Steven (PR #122), 2026-12-09 |
| Jira | GPW-143, epic GPW-58 |
| Requirements | Research Task (Unit 5, UI/UX trends) and Implementation Task: persistent dark mode, accessibility, design system; GPW-135 (Zustand `ui` store) |

## Context

The web app has one light theme and no accessibility check. Its colors live in `apps/web/src/styles/tokens.css` as palette names (`--navy-900`, `--slate-200`, `--white`…), and `app.css` uses those names directly in about 250 rules, plus 11 colors written by hand. A palette name says what a color *is*, not what it is *for*, so a dark theme cannot swap it. This task adds semantic tokens (what each color is for, with the same names as the Figma variables: `color/bg/page` → `--color-bg-page`), moves `app.css` onto them, and gives them dark values. The theme choice is kept in the `ui` store of GPW-135.

**Decisions (Joel, 2026-12-09):** the header toggle switches between light and dark only; there is no "follow the system" option in the UI, but the first visit follows the system. Approach: semantic tokens plus an automated accessibility check with axe in the Playwright tests (rejected: dark rules per component, which duplicate every color and leave new components without a dark theme).

## Domain model (DDD)

Not applicable: presentation only. No aggregate, API or domain event changes.

## Acceptance criteria

1. **Given** a first visit with the system in dark mode, **when** any screen loads, **then** it shows the dark theme with no white flash; with the system in light mode it shows the light theme.
2. **Given** any screen, **when** the user presses the theme button in the header, **then** the whole app switches theme at once, and the button's accessible name says what it will do next ("Activar modo oscuro" / "Activar modo claro").
3. **Given** the user chose a theme, **when** they reload, open a new tab or the system theme changes, **then** their choice stays (key `live-auctions.ui`, GPW-135).
4. **Given** `app.css`, **when** the tests run, **then** it uses only semantic color tokens: no palette names and no hand-written colors outside `tokens.css` (product photo gradients excepted).
5. **Given** the sign-in, list, auction room and publish screens, **when** the axe check runs in each theme, **then** it reports no WCAG 2.2 A or AA violation: text contrast of at least 4.5:1 (3:1 for large text and focus outlines), a label on every input, a name on every button and link, and touch targets of at least 24 × 24 px.
6. **Given** the auction room, **when** it is used with the keyboard only, **then** every control is reachable in a logical order, the focus is always visible, and a bid can be placed with Enter.
7. **Given** the four screens, **when** Lighthouse (Accessibility) runs on them in each theme, **then** the score is at least 90, and the screenshots are attached to this spec.

## Contract

| Interface | Change |
|---|---|
| REST API, STOMP | None |
| `<html>` | `data-theme="light" \| "dark"` when the user chose a theme; no attribute while the system decides. `color-scheme` follows the theme, so native controls and scrollbars match |
| `tokens.css` | New semantic tokens (`--color-bg-*`, `--color-text-*`, `--color-border-*`, `--color-action-*`, `--color-accent-*`, `--color-status-*`, `--color-focus`) with light and dark values; the palette stays as their source |
| `ui` store (GPW-135) | `theme` keeps `'system' \| 'light' \| 'dark'`; the toggle only writes `light` or `dark` |
| Header | New theme button, next to search on mobile and next to the account link on desktop |
| Dev dependency | `@axe-core/playwright` (tests only, not shipped) |

## Plan

- `tokens.css`: semantic tokens with light values in `:root`, dark values in `[data-theme="dark"]` and in `@media (prefers-color-scheme: dark) { :root:not([data-theme]) }`. The media query covers the first visit without JavaScript, so there is no flash (criterion 1). Dark values are chosen from the navy palette and checked for contrast before use.
- `app.css`: replace every palette name and hand-written color with a semantic token; add a visible `:focus-visible` outline built on `--color-focus`.
- `lib/theme.ts`: applies the store's theme to `<html>` (`data-theme` and `color-scheme`) on start and on every change; `useTheme()` returns the theme on screen (resolving `system` with `matchMedia`) and `toggle()`.
- `components/ThemeToggle.tsx`: icon button (sun / moon) with an accessible name and a 44 px target.
- Accessibility fixes found by axe and the keyboard pass on the four screens, kept small.
- `e2e/a11y.spec.ts`: axe on the four screens in each theme (tags `wcag2a`, `wcag2aa`, `wcag21aa`, `wcag22aa`).
- **Risks:** the token migration touches most of `app.css`; every screen is compared in both themes before the PR. A user who picked dark on a light system may see a short light frame before the JavaScript runs, because the Content-Security-Policy (`script-src 'self'`) forbids an inline script in `index.html`.

## Tasks

- [x] Semantic tokens with light and dark values; `app.css` on them; test for criterion 4
- [x] Theme applied to `<html>`, `useTheme()`, toggle in the header, with tests
- [x] axe check of the four screens in both themes, and the fixes it asks for
- [x] Keyboard pass of the auction room
- [x] Lighthouse screenshots attached; spec status *Done* (status changes when the code is merged)

## Results

Lighthouse 12.8 (Accessibility, desktop preset) against `vite preview`, demo data, theme chosen in the `ui` store. Screenshots in [GPW-143/](GPW-143/).

| Screen | Light | Dark |
|---|---|---|
| Sign-in (`/ingresar`) | 100 ([report](GPW-143/lighthouse-sign-in-light.png)) | 100 ([report](GPW-143/lighthouse-sign-in-dark.png), [screen](GPW-143/screen-sign-in-dark.png)) |
| Auction list (`/subastas`) | 100 ([report](GPW-143/lighthouse-list-light.png)) | 100 ([report](GPW-143/lighthouse-list-dark.png), [screen](GPW-143/screen-list-dark.png)) |
| Auction room (`/subastas/auc-1`) | 100 ([report](GPW-143/lighthouse-room-light.png)) | 100 ([report](GPW-143/lighthouse-room-dark.png), [screen](GPW-143/screen-room-dark.png)) |
| Publish (`/vender`) | 100 ([report](GPW-143/lighthouse-publish-light.png)) | 100 ([report](GPW-143/lighthouse-publish-dark.png), [screen](GPW-143/screen-publish-dark.png)) |

What axe found and this task fixed. The check is `e2e/a11y.spec.ts` (`npm run test:e2e -w live-auctions-web`); it needs the demo data, so the pipeline, which tests the Docker image against the real API, skips it like the other `@mock-data` tests:

- The gold "Vender un artículo" link in the header took the grey color of the other header links (1.4:1 on gold).
- The red of the error messages, the urgent countdown and the "En vivo" badge was 3.3:1 to 3.8:1 on light backgrounds; they use the darker red of the error toast now.
- The account link was named "Mi cuenta" but showed only the initials (WCAG 2.5.3, label in name).
- The preview card on the publish screen was hidden from screen readers but still took the keyboard focus; it is `inert` now.
- The prototype notice above the header was outside every landmark; it is a named region now.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | System dark emulated, no stored choice → page background is the dark token from the first paint | E2E (Playwright `colorScheme`) |
| 2 | Click the toggle → `data-theme` changes, accessible name changes | Unit (Vitest) |
| 3 | Choose dark, reload with the system light → still dark | Unit and E2E |
| 4 | Scan `app.css` for palette names and color literals | Unit |
| 5 | axe on the four screens × two themes, no violations | E2E |
| 6 | Tab through the room, place a bid with Enter, focus outline visible | E2E and manual |
| 7 | Lighthouse Accessibility ≥ 90, screenshots | Manual |

## Out of scope

- A "follow the system" option in the UI (decision above).
- A dark mode in the Figma file (its Color collection has only a Light mode); a follow-up can add it with the same token names.
- Native status bar colors in the Android and Electron builds.
- Screens other than the four named here (account, how it works) beyond what the token migration gives them for free.

## Open questions for the Product Owner

- None.
