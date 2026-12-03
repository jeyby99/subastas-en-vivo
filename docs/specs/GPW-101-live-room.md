# GPW-101 — Build the HTTP + STOMP adapter and connect the live auction room

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | |
| Jira | GPW-101, story GPW-71 (US-13) |
| Requirements | FR-010, OBJ-01, PO-06; stories GPW-71 (US-13), GPW-72 (US-14), GPW-75 (US-17) |

## Context

The sign-in (GPW-99) and catalog (GPW-100) screens already call the API in `VITE_API_MODE=http`, but the
auction room still fails there: bids and the bid history are not connected, and nothing is pushed in real
time. The API side is done: `POST` and `GET /api/auctions/{id}/bids` (GPW-97) and the STOMP topics at `/ws`
(GPW-98). This task connects the room to them through the `AuctionApi` interface (ADR-0001), so a buyer on
one device sees a bid placed from another device without reloading. It builds on GPW-99 (#70), which
builds on GPW-100 (#63).

## Domain model (DDD)

- **Bounded context:** Bidding, with Realtime for delivery.
- **Aggregate and entities touched:** read only. The client shows the `Auction` aggregate and its `Bid`
  entities as the server confirms them; it never decides the price, the leader or the status.
- **Invariants this task must protect:**
  - The room never shows an older state after a newer one: an event whose `version` is not greater than the
    cached auction `version` is ignored (ADR-0002, rule 5).
  - One bid attempt is one `Idempotency-Key`. Retrying the same attempt reuses the key, so the server can
    answer `200` with the original bid instead of creating a second one.
- **Domain events consumed:** `PriceEvent` (`/topic/auctions/{id}/price`) and `BidEvent`
  (`/topic/auctions/{id}/bids`), published after commit. `StatusEvent` is handled when the server publishes
  it, which comes with closing and awarding (M4).
- **New terms:** none.

## Acceptance criteria

1. **Given** `VITE_API_MODE=http` and an open auction, **when** I open its room, **then** it shows the price,
   status and closing time from `GET /api/auctions/{id}` and the bids from `GET /api/auctions/{id}/bids`.
2. **Given** I am in the room, **then** the app keeps a STOMP connection to `/ws` subscribed to the price, bids
   and status topics of that auction, and drops the subscription when I leave the room.
3. **Given** another user's bid is accepted, **when** its events arrive, **then** the price, bid count,
   leader and history update without a reload; an event with a `version` not newer than the one shown is ignored.
4. **Given** the connection drops, **when** it comes back, **then** the room subscribes again and reloads the
   auction and its bids, so events missed in between are not lost.
5. **Given** I am a signed-in buyer, **when** I bid, **then** the app sends `POST /api/auctions/{id}/bids`
   with my token and a new `Idempotency-Key`.
6. **Given** a bid attempt fails without a contract error (network failure or `5xx`), **when** it is retried,
   automatically or by sending the same amount again, **then** the retry reuses the same `Idempotency-Key`.
   A new amount, a contract error or a success starts a new key.
7. **Given** the server answers `BID_TOO_LOW` with `params.minimum`, **then** the message shows that minimum.
8. No page imports the HTTP or STOMP adapter; the pages use only `api` from `src/api` (ADR-0001).

## Contract

No change to `docs/api/openapi.yaml`. Changes inside the web app:

| Interface | Change |
|---|---|
| `AuctionApi.watchAuction(auctionId, onResync)` | New. Asks the adapter to receive the events of one auction until the returned function is called. `onResync` runs each time the subscription starts on a new connection (the first one included), so the room reloads what it may have missed. The mock receives every event already, so it does nothing |
| `AuctionApi.subscribe(listener)` | Unchanged. In `http` mode it receives the events of the watched auctions |
| `AuctionApi.bidHistory`, `AuctionApi.placeBid` | Now call the API in `http` mode |
| `HttpClient` | Accepts extra request headers, for `Idempotency-Key` |
| `@stomp/stompjs` | New dependency, as planned in ADR-0001 |

## Plan

- `api/http/realtime.ts`: one `@stomp/stompjs` client for the app. It connects only while at least one auction
  is watched, counts watches per auction, subscribes again after a reconnect and calls `onResync`. It reads
  the JSON of each message and passes events with a known `type` to the listeners. The broker URL is the API
  address with `ws`/`wss` and `/ws`; in the browser that is the page's own origin, where Nginx proxies `/ws`.
- `api/http/httpApi.ts`: `bidHistory`, `placeBid` (with the `Idempotency-Key` header), `subscribe` and
  `watchAuction` on top of the realtime client.
- `lib/queries.ts`: `useWatchAuction(id)`, which watches the auction while the room is open and reloads the
  auction and its bids on reconnect.
- `pages/AuctionRoom.tsx`: use `useWatchAuction`, keep the key of a failed attempt for the retry, retry a
  network failure once, show `params.minimum` for `BID_TOO_LOW`, and reload the history after a bid.
- Risk: the Android and desktop apps call API Gateway, whose HTTP API does not proxy WebSocket
  (`infra/aws/README.md`). In those apps the room still loads and bids, but without live updates until
  the infrastructure offers `wss://` (tracked with GPW-113). The browser is not affected.

## Tasks

- [x] `HttpClient` request headers, and `bidHistory` and `placeBid` in the HTTP adapter, with unit tests.
- [x] STOMP realtime client with watch counting, reconnect and event parsing, with unit tests.
- [x] `watchAuction` in `AuctionApi`, the mock and the room, with unit tests.
- [x] Idempotency key reuse on retry and the `BID_TOO_LOW` minimum in the room, with unit tests.
- [x] `@stomp/stompjs` is left out of the mock build: the bundle in `mock` mode keeps its size.
- [x] Manual check against the local stack on 2026-12-03 (API jar of this branch on a local PostgreSQL,
  Vite in `http` mode, Chromium). A seller published an auction. Buyer A watched the room in the browser
  and buyer B bid through the REST API as a second client:
  - B's bid (`201`) showed in A's room without a reload or any REST request: price, bid count, history
    and the next minimum ($105). The page kept one WebSocket open through the Vite proxy.
  - A's bid from the room answered `201` and showed "Vas ganando con $105".
  - A bid below the minimum answered `409 BID_TOO_LOW` with `params.minimum` as a number (110.0).
  - The API was stopped and started again, and B bid right after it came back. The room reconnected on
    its own, reloaded the auction and its bids, and showed "Te superaron con $110". B's next bid ($115)
    arrived live again without a REST request.
  - Leaving the room closed the WebSocket.
  Docker Desktop could not start containers on that machine, so the stack ran without `compose.local.yml`.
- [ ] Reviewed by Jhon.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 5 | Adapter tests with a mocked client; manual check against the local stack | Unit, manual |
| 2, 4 | Realtime client tests with a fake STOMP client: connect on first watch, disconnect on last, resubscribe and `onResync` | Unit |
| 3 | Existing `applyEvent` version check; manual check with two browsers | Unit, manual |
| 6, 7 | Room tests: same key after a network failure, new key after a contract error, minimum in the message | Unit |
| 8 | Imports reviewed in the PR; pages import only `../api` | Review |

## Out of scope

- Closing auctions on the server and publishing `StatusEvent` (M4, GPW-81).
- Live prices on the auction list page; it refreshes when opened.
- WebSocket through API Gateway for the Android and desktop apps (GPW-113).
- Where the session token is kept (GPW-126).

## Open questions for the Product Owner

1. **PO-06 and the room.** Story GPW-71, criterion 3, says the room has no countdown and no bid history
   (decision PO-06), but the room follows the Figma design and shows both, as the Sprint 2 review noted.
   This task keeps them and connects the history to the API. Should they be removed, or should PO-06 change?
