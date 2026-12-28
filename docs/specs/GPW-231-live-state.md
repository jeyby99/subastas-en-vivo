# GPW-231 — Cached state with TanStack Query and live state with Zustand

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#238) |
| Jira | GPW-231; updates the state rule of [GPW-135](GPW-135-zustand-state.md) and builds on GPW-78 (#161) |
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

The connection state has one listener, `watchConnection()` of GPW-78. The `live` store keeps its value, and `useOnline()` reads it from there.

## Domain model (DDD)

- **Bounded context:** Bidding and Realtime, on the client only.
- **Invariants this task must protect:** only the server accepts a bid; an event with an older `version` never replaces a newer one; one attempt keeps one `Idempotency-Key`.
- **Domain events consumed:** `price`, `bid` and `status`, without changes.
- **New terms:** *pending bid*, a bid sent and not answered yet. It is not an accepted bid and does not change the current price.

## Acceptance criteria

1. **Given** a buyer who bids, **when** the request leaves, **then** the bid appears at once above the history, labelled "Enviando" and with a different look from a real bid. It does not change the price, the number of bids, the leader or the winner. If the connection drops, it does not stay there as sent.
   This replaces the part of the invariant of GPW-78 that keeps an unconfirmed bid out of the history. The rest of that invariant stays.
2. **Given** a pending bid, **when** the API accepts it, **then** it becomes a normal bid, once, even if its STOMP event arrives before the answer.
3. **Given** a pending bid, **when** the API rejects it or cannot be reached, **then** it disappears, the reason is next to the form, and no other bid is lost.
4. **Given** another person's bid, **then** the room changes through the WebSocket with no new `GET`.
5. **Given** a lost connection, **then** the room says that it is reconnecting; **when** it returns, **then** the notice goes and the auction is loaded again.
6. **Given** publishing, sign-in and register, **then** each one shows its pending, error and success states, and a double click sends one request.
7. **Given** the app opened without a connection after a previous visit, **then** the last catalogue is on screen, marked as not up to date, and it is not possible to bid.
   The Android and Windows apps carry their own files, so there it covers opening the app. In the browser, `sw.js` does not store the page, so it covers a page that is already open or an API that does not answer, not a reload.
8. **Given** the stored cache, also after visiting a room, **then** it has only the catalogue, without token, user, bids, mutations, `sellerId`, `sellerName`, `leaderId`, `winner` or `winnerBidId`. The cards work without those fields. It is ignored after 24 hours or when the app version changes.
9. **Given** the Android and Windows apps, **then** criteria 1, 4 and 7 work there, with evidence.
10. **Given** a PROD build, **then** it does not include TanStack Query Devtools.
    Found while coding: they need inline styles, which our Content-Security-Policy blocks. They run only in development and no build has them, QA included.

## Contract

| Interface | Change |
|---|---|
| REST API and STOMP topics | None |
| `localStorage` | New key `live-auctions.catalog`, with the catalogue only |
| New module | `apps/web/src/stores/live.ts` |
| New dependencies | `@tanstack/react-query-persist-client`, `@tanstack/query-sync-storage-persister` and, for development only, `@tanstack/react-query-devtools`, all in the version of `react-query` |

## Plan

- `stores/live.ts`: `connection`, `lastEvent` by auction and `pendingBid` by auction. Not persisted.
- **Order:** the code starts after #161 is merged.
- `lib/connection.ts`: the only listener of `watchConnection()` writes in the `live` store, and `useOnline()` reads from it. The notice and the reload of #161 stay as they are.
- `lib/queries.ts`: `applyEvent` records the last event and keeps patching the TanStack cache.
- `pages/AuctionRoom.tsx`: `onMutate` saves the pending bid, `onError` removes it, and `onSettled` removes it and synchronises. The history draws the pending bid above the real ones.
- `pages/Sell.tsx`, `pages/Auth.tsx`: `useMutation`. GPW-229 (#200) adds an `Idempotency-Key` to publishing: `Sell.tsx` follows its rule for creating and keeping the key. Jhon and Steven agree on who changes the file first.
- `App.tsx`: persists only the exact key `['auctions']`. A filter by prefix would also store `['auctions', id]` and `['auctions', id, 'bids']`. Mutations are never stored, and the fields of criterion 8 are removed before saving.
- That query has a `gcTime` of 24 hours, equal to the `maxAge` of the stored copy, and `buster` is the version of the app. With the default of 5 minutes, the catalogue would be lost long before.
- `pages/AuctionList.tsx`: the notice also appears when the request fails and the stored copy is on screen, because `useOnline()` only knows about the API while a room is open.
- `pages/Account.tsx`: it waits for the answer of the API before it uses `sellerId` or `leaderId`. With the stored copy, it would tell a winning buyer that they were outbid.
- **Why the pending bid is not written in the TanStack cache:** a STOMP event can arrive between the bid and its answer. Restoring a copy taken before the bid would erase that event. Outside the cache, going back is only removing the pending bid.
- **Risk:** an old catalogue taken as current. It is marked on screen, and it is loaded again when the connection returns.

## Tasks

- [x] `live` store and connection state, with tests
- [x] Pending bid, with tests of acceptance, rejection and an event before the answer
- [x] `useMutation` in publishing, sign-in and register
- [x] Persisted catalogue and its notice
- [x] Devtools in development; *State* section of `apps/web/README.md`
- [ ] Evidence on Android and Windows

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Late answer, rejection, network failure and event before the answer | Unit and E2E |
| 4, 5 | Event without `fetch`; connection closed and opened again | Unit |
| 6 | Two quick clicks send one request | Unit |
| 7 | Request that fails with the stored copy on screen: the catalogue shows the notice; the account waits for the API | Unit |
| 7, 8 | Connection lost with the page open, without a reload; content of `localStorage` after visiting a room | E2E |
| 8 | Cards without the removed fields; a copy older than 24 hours or of another version | Unit |
| 9 | Recording of both apps against QA | Manual |
| 10 | Search in the files of the PROD build | CI |

## Out of scope

- Bidding or publishing without a connection: a bid sent later could be for an old price.
- Changes in the API.
- Storing the page in `sw.js` to open the website without a connection.

## Open questions for the Product Owner

- None. The Product Owner accepted the split, with the live session in Zustand and the auctions in TanStack Query. The instructor's answer is **pending confirmation**: Julián will show him the table of this spec. The code does not wait for it.
