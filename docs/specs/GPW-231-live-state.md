# GPW-231 — Cached state with TanStack Query and live state with Zustand

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Ávila |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-231; updates the state rule of [GPW-135](GPW-135-zustand-state.md) |
| Requirements | Instructor's feedback of 2026-12-22: TanStack in desktop and mobile, state kept in a cache, the state of the asynchronous mutation, and Zustand for what arrives by WebSocket |

## Context

Windows and Android load the build of `apps/web`, so they already use TanStack Query and Zustand. Three things are missing:

- A bid shows "Enviando tu puja…", but it does not appear in the history until the server answers.
- Publishing, sign-in and register call the API without `useMutation`.
- The cache is lost when the app closes, and Zustand holds nothing of what arrives by WebSocket.

## The rule: each piece of state has one owner

| State | Owner | Change |
|---|---|---|
| Auctions, bids, results | TanStack Query, updated by the STOMP events | None |
| Signed-in user | TanStack Query, `['me', token]` | None |
| Token, theme | Zustand, persisted | None |
| **Live session:** connection state, last event and its version per auction, the bid being sent | **Zustand `live` store, in memory** | New |
| Filters and search | URL | None |

The price never goes to the `live` store. Two copies of a price could disagree, and the buyer would not know which one is true.

## Domain model (DDD)

- **Bounded context:** Bidding and Realtime, on the client only.
- **Invariants this task must protect:** only the server accepts a bid; an event with an older `version` never replaces a newer one; one attempt keeps one `Idempotency-Key`.
- **Domain events consumed:** `price`, `bid` and `status`, without changes.
- **New terms:** *pending bid*, a bid sent and not answered yet. It is not an accepted bid and does not change the current price.

## Acceptance criteria

1. **Given** a buyer who bids, **when** the request leaves, **then** the bid appears at once in the history as "Enviando", and the current price does not change.
2. **Given** a pending bid, **when** the API accepts it, **then** it becomes a normal bid, once, even if its STOMP event arrives before the answer.
3. **Given** a pending bid, **when** the API rejects it or cannot be reached, **then** it disappears, the reason is next to the form, and no other bid is lost.
4. **Given** another person's bid, **then** the room changes through the WebSocket with no new `GET`.
5. **Given** a lost connection, **then** the room says that it is reconnecting; **when** it returns, **then** the notice goes and the auction is loaded again.
6. **Given** publishing, sign-in and register, **then** each one shows its pending, error and success states, and a double click sends one request.
7. **Given** the app opened without a connection after a previous visit, **then** the last catalogue is on screen, marked as not up to date, and it is not possible to bid.
8. **Given** the stored cache, **then** it has no token, user, bids or names of people, and it is ignored after 24 hours or when the app version changes.
9. **Given** the Android and Windows apps, **then** criteria 1, 4 and 7 work there, with evidence.
10. **Given** a PROD build, **then** it does not include TanStack Query Devtools.

## Contract

| Interface | Change |
|---|---|
| REST API and STOMP topics | None |
| `localStorage` | New key `live-auctions.catalog`, with the catalogue only |
| New module | `apps/web/src/stores/live.ts` |
| New dependencies | `@tanstack/react-query-persist-client`, `@tanstack/query-sync-storage-persister` and, for development and QA, `@tanstack/react-query-devtools`, all in the version of `react-query` |

## Plan

- `stores/live.ts`: `connection`, `lastEvent` by auction and `pendingBid` by auction. Not persisted.
- `api/http/realtime.ts`: reports connected and disconnected; today it only reports the new connection.
- `lib/queries.ts`: `applyEvent` records the last event and keeps patching the TanStack cache.
- `pages/AuctionRoom.tsx`: `onMutate` saves the pending bid, `onError` removes it, and `onSettled` removes it and synchronises. The history draws the pending bid above the real ones.
- `pages/Sell.tsx`, `pages/Auth.tsx`: `useMutation`.
- `App.tsx`: persists only the `['auctions']` query, with the names removed before saving.
- **Why the pending bid is not written in the TanStack cache:** a STOMP event can arrive between the bid and its answer. Restoring a copy taken before the bid would erase that event. Outside the cache, going back is only removing the pending bid.
- **Risk:** an old catalogue taken as current. It is marked on screen, and it is loaded again when the connection returns.

## Tasks

- [ ] `live` store and connection state, with tests
- [ ] Pending bid, with tests of acceptance, rejection and an event before the answer
- [ ] `useMutation` in publishing, sign-in and register
- [ ] Persisted catalogue and its notice
- [ ] Devtools in development and QA; *State* section of `apps/web/README.md`
- [ ] Evidence on Android and Windows

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Late answer, rejection, network failure and event before the answer | Unit and E2E |
| 4, 5 | Event without `fetch`; connection closed and opened again | Unit |
| 6 | Two quick clicks send one request | Unit |
| 7, 8 | Browser offline after a visit; content of `localStorage` | E2E |
| 9 | Recording of both apps against QA | Manual |
| 10 | Search in the files of the PROD build | CI |

## Out of scope

- Bidding or publishing without a connection: a bid sent later could be for an old price.
- Changes in the API.

## Open questions for the Product Owner

- Does the instructor accept this split, with the live session in Zustand and the auctions in TanStack Query? Proposal: yes, and we show him the table of this spec.
