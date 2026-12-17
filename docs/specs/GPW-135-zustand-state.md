# GPW-135 — Manage client state with Zustand and server state with TanStack Query refreshed by STOMP events

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Steven (PR #120), 2026-12-09 |
| Jira | GPW-135 |
| Requirements | Instructor request: Zustand for client state and TanStack Query for server state; ADR-0004 (session token in `localStorage` behind the CSP) |

## Context

The web app keeps its server data (auctions, bids) in TanStack Query (`apps/web/src/lib/queries.ts`). STOMP events already patch those caches (`applyEvent`) without copying server data elsewhere. The session lives in a React Context (`apps/web/src/lib/session.tsx`) that holds the token, stored raw in `localStorage` under `live-auctions.token`, and the user returned by `GET /api/auth/me`. Filters and search live in the URL (`?q=`, `?categoria=`), so they can be shared and work with the browser's Back button. There is no Zustand yet, and no store for UI preferences.

**Rule of this task: each kind of state has one owner.**

| State | Owner | Why |
|---|---|---|
| Session token | Zustand `session` store, persisted | The browser owns it: it comes from sign-in and must survive a reload (ADR-0004) |
| Signed-in user (name, role) | TanStack Query, key `['me', token]` | The server owns it (`GET /api/auth/me`); a copy in Zustand could go stale |
| Auctions, bids, results | TanStack Query, patched by STOMP events | Server data (unchanged by this task) |
| UI preferences (theme) | Zustand `ui` store, persisted | The browser owns it; GPW-143 uses it for dark mode |
| Filters and search | URL query string | Shareable links and Back button (unchanged) |

The Jira issue lists "user, token" for the session store. The user is server data, and the definition of done says "No server data copied into Zustand", so the store keeps only the token and the user comes from TanStack Query.

## Domain model (DDD)

Not applicable: client-side state only. No aggregate, API or domain event changes.

## Acceptance criteria

1. **Given** a signed-in user, **when** the page reloads, **then** the user is still signed in: the token is read from `localStorage` (same key `live-auctions.token`, same raw format as today, so nobody is signed out by this change) and the user is loaded once from `GET /api/auth/me`.
2. **Given** a sign-in or a sign-up, **when** it succeeds, **then** the token goes to the `session` store and the user returned by the API goes straight into the `['me', token]` query, with no extra `GET /api/auth/me`.
3. **Given** a stored token, **when** the API rejects it, **then** the token is removed and the app shows the signed-out state. **When** the API cannot be reached, **then** the token is kept, so a later reload can sign in again (same as today).
4. **Given** a signed-in user, **when** they sign out, **then** the store and `localStorage` no longer hold the token, and the `['me', …]` queries are removed from the cache.
5. **Given** two tabs of the app, **when** the user signs in or out in one, **then** the other follows within a moment (`storage` event).
6. **Given** the `ui` store, **when** the theme is set to `light`, `dark` or `system` (default), **then** it survives a reload (key `live-auctions.ui`). This task only stores the value; GPW-143 adds the toggle and applies it.
7. **Given** the auction room, **when** a STOMP price, bid or status event arrives, **then** the TanStack Query caches are patched (or invalidated) and nothing is copied into Zustand; no extra `GET` is made (unchanged behaviour, now documented and tested).
8. **Given** the screens that use the session (header, sign-in, sign-up, room, publish, account), **when** this change lands, **then** they work as before: `useSession()` keeps its interface (`user`, `token`, `ready`, `login`, `register`, `logout`).

## Contract

| Interface | Change |
|---|---|
| REST API | None |
| `localStorage` | `live-auctions.token` unchanged (raw token). New `live-auctions.ui` (JSON, `{ theme }`) |
| `useSession()` | Same fields and functions; `SessionProvider` is no longer needed and is removed from `App.tsx` |
| New modules | `apps/web/src/stores/session.ts` (`useSessionStore`: `token`, `setToken`, `clear`) and `apps/web/src/stores/ui.ts` (`useUiStore`: `theme`, `setTheme`) |

## Plan

- Add `zustand` (5.x, exact version) to `apps/web`.
- `stores/session.ts`: Zustand store with the `persist` middleware and a small storage adapter that reads and writes the raw token under `live-auctions.token`, so the stored format does not change. A `storage` event listener rehydrates the store when another tab changes the key.
- `stores/ui.ts`: Zustand store with `persist` under `live-auctions.ui`; `theme: 'system' | 'light' | 'dark'`.
- `lib/session.tsx` becomes a hook module: `useSession()` reads the token from the store and the user from `useQuery({ queryKey: ['me', token], queryFn: () => api.me(token), enabled: Boolean(token) })`. An API rejection (`isApiError`) clears the token; a network error keeps it. `login` and `register` call the API, set the token and seed the `me` query with the returned user. `logout` clears the token and removes the `me` queries.
- `App.tsx`: remove `SessionProvider`.
- `lib/queries.ts`: no change in behaviour; add `keys.me(token)`.
- `apps/web/README.md`: a short *State* section with the table of the Context section.
- **Risks:** components that rendered under `SessionProvider` in tests need a `QueryClientProvider` instead; the hook needs the same `QueryClient` the app uses (already provided in `App.tsx`).

## Tasks

- [ ] `zustand` dependency, `session` and `ui` stores, with tests
- [ ] `useSession()` on top of the store and TanStack Query, with tests; remove `SessionProvider`
- [ ] Tests that prove STOMP events patch the caches without extra requests (criterion 7)
- [ ] *State* section in `apps/web/README.md`
- [ ] Spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Stored raw token → `me` called once with it, user shown; store holds the token | Unit (Vitest) |
| 2 | `login` → token stored, user shown, `me` not called | Unit |
| 3 | `me` rejects with an API error → token removed; network error → token kept | Unit |
| 4 | `logout` → `localStorage` key removed, `['me', …]` query gone | Unit |
| 5 | Dispatch a `storage` event for the key → the store follows | Unit |
| 6 | `setTheme('dark')`, recreate the store from `localStorage` → `dark` | Unit |
| 7 | A STOMP price event patches `['auctions', id]` and no fetch function is called again | Unit |
| 8 | Existing page tests and the Playwright flow pass unchanged | Unit and E2E |

## Out of scope

- The theme toggle, dark colours and `data-theme` (GPW-143).
- Moving filters out of the URL.
- Refresh tokens or an `HttpOnly` cookie (ADR-0004 keeps the token in `localStorage`).

## Open questions for the Product Owner

- None.
