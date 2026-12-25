# GPW-78 — Recover the room from a lost connection

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | To be named in the PR |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-16 |
| Jira | GPW-78 (US-20), epic GPW-53 |
| Requirements | FR-023, NFR-024, UC-03 (A8) |

## Context

The STOMP client already reconnects on its own and the room reloads the auction on each new connection
(GPW-101), but the buyer is never told the connection dropped: the room keeps showing a price that may be
stale and still lets them bid on it. This task warns the buyer while offline, blocks bidding until the room
is back, and reloads the price when the connection returns. It builds on GPW-77 (#160). Android (Capacitor)
and desktop (Electron) run the same web app in Chromium, which fires the same `online`/`offline` events.

## Domain model (DDD)

- **Bounded context:** Realtime, for the Bidding screens.
- **Aggregate and entities touched:** read only: the `Auction` aggregate shown in the room.
- **Invariants this task must protect:**
  - Only a bid the server confirmed counts: the room never shows an unconfirmed bid as the price, in the
    history or as "accepted"; a retry reuses its `Idempotency-Key` (GPW-101), so it never counts twice.
  - The buyer does not bid on a price the room cannot trust: no bid is sent while offline, nor after the
    connection returns until the reload of the auction and its bids succeeds.
- **Domain events consumed:** the same; after a reconnect the room reloads instead of replaying missed events.
- **New terms:** *Offline*: the browser has no network, or the realtime connection to the API dropped.

## Acceptance criteria

1. **Given** my network disconnects, **then** an alert in the room tells me I am offline and that I cannot bid
   until it is back.
2. **Given** the network returns, **then** the room reconnects within 10 seconds and reloads the auction and
   its bids (target pending measurement in QA). It says that it is updating, and only when the reload
   succeeds does it say that the price is up to date and allow bids. If the reload fails, it says so, keeps
   bidding blocked and offers to try again.
3. **Given** a bid was not confirmed by the server, **then** it does not count: the price, the history and my
   status do not change, and the bid button stays disabled while offline.

## Contract

No change to `docs/api/openapi.yaml`.

| Interface | Change |
|---|---|
| `AuctionApi.watchConnection(listener)` | New. Tells `listener` when the realtime connection drops (`false`) and comes back (`true`). The mock never calls it |
| `Realtime.watchConnection(listener)` | New, from the STOMP `onConnect` and `onWebSocketClose`. A first connection that cannot open counts as a drop, and a room that opens during a drop is told at once. Closing the connection because no room watches is not a drop |
| STOMP `reconnectDelay` | 5 s → 3 s, so a reconnect starts within 3 s of the network and finishes well within 10 s |
| `useOnline()` in `src/lib/connection.ts` | New hook: browser `online`/`offline` events and the realtime connection |

## Plan

- `src/api/http/realtime.ts`, `src/api/client.ts`, `src/api/http/httpApi.ts`, `src/api/mock/mockApi.ts`:
  `watchConnection`.
- `src/lib/connection.ts`: `useOnline()`.
- `src/pages/AuctionRoom.tsx`: offline alert; on the way back, invalidate the auction query (it also covers
  a short drop the STOMP client did not notice) and wait for it before showing "Conexión recuperada"; the bid
  button is disabled and the submit does nothing while offline and until that reload succeeds. The answer of
  a reload that a new drop interrupted does not count.
- Risk: the 10-second target is not measured yet; record the time in the QA release checklist.

## Tasks

- [x] `watchConnection` in the realtime client and the API adapters, with tests.
- [x] `useOnline` with tests.
- [x] Offline alert, blocked bidding and reload in the room, with tests.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `connection.test.tsx`: the `offline` event or a realtime drop makes `useOnline` false; room test: alert shown | Unit (Vitest) |
| 2 | `realtime.test.ts`: listeners get `false` on a drop and `true` on the reconnect, not on a close on purpose; room tests, also with the real queries (`AuctionRoom.reconnect.test.tsx`): a slow reload, a failed reload of the auction or only of its bids, a retry, and a second drop during the reload. In QA: turn the network off and on and time the reconnect | Unit (Vitest), manual |
| 3 | Room tests: offline, the button is disabled and no bid is sent; a network failure leaves price, history and status unchanged | Unit (Vitest) |

## Out of scope

- Queuing a bid to send it when the connection is back: a bid on a stale price is what this story prevents.
- Measuring the reconnect time in PROD.
