# GPW-77 — Show the buyer's bid status and tell them when they are outbid

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | To be named in the PR |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-16 |
| Jira | GPW-77 (US-19), epic GPW-53 |
| Requirements | FR-022, NFR-002, PO-07 |

## Context

The bid panel already shows a line for "sending", "leading", "outbid" and the closed result (GPW-101,
GPW-134), but "sending" and "closed" look the same, and when another buyer takes the lead the line just
changes text: nothing tells the buyer who is looking elsewhere on the page. This task gives each status its
own text and color and shows an in-app notification at the moment the buyer is outbid. It builds on GPW-76
(#159). Android and desktop package the same web app.

## Domain model (DDD)

- **Bounded context:** Bidding, with Realtime for delivery.
- **Aggregate and entities touched:** read only: the `Auction` aggregate (`leaderId`, `currentPrice`) and the
  buyer's `Bid` entities in the history.
- **Invariants this task must protect:**
  - Only the server decides who leads: "outbid" comes from `leaderId` in a `PriceEvent` or a reload, never from
    the browser.
  - Being outbid is told only inside the app: no e-mail and no push (FR-022).
- **Domain events consumed:** `PriceEvent` (a new `leaderId`), already handled by the realtime cache.
- **New terms:** *Bid status* as the buyer sees it: `pending` (sent, no answer yet), `accepted` (the buyer
  leads), `outbid` (the buyer has a bid but someone else leads), `closed` (the auction ended; the text says
  the result). It maps to the API `BidStatus` (`ACCEPTED`, `OUTBID`, `WON`/`LOST` → closed).

## Acceptance criteria

1. **Given** I have a bid, **then** the panel shows its status as one of pending, accepted, outbid or closed,
   each with its own text and color.
2. **Given** I lead and another bid exceeds mine, **when** the new price reaches the room, **then** my status
   becomes "outbid" and an in-app notification says so with the new price. Opening a room where I am already
   outbid shows the status but no notification.
3. No e-mail or push notification is sent for being outbid.

## Contract

No change to `docs/api/openapi.yaml` or the STOMP topics.

| Interface | Change |
|---|---|
| `bidStatusView(input)` in `src/lib/bidStatus.ts` | New. Returns the status, its text and its CSS class for the panel |
| Room toast | New kind `outbid`, with `role="alert"` and the danger colors |
| `.bid-status.pending` | Dashed gold border, so it no longer looks like `closed` |

## Plan

- `apps/web/src/lib/bidStatus.ts`: pure function from (closed result, sending, leading, has a bid, price) to
  `{ status, className, text }`.
- `apps/web/src/pages/AuctionRoom.tsx`: use it; remember whether the buyer led on the last render and, when
  that turns false while the auction is still open and the buyer is signed in, show the `outbid` toast.
- `apps/web/src/styles/app.css`: `.bid-status.pending` and `.toast.outbid`.
- API: nothing. `AuctionEvents` only publishes STOMP events, and the only e-mail sender is for payments.

## Tasks

- [ ] `bidStatusView` with unit tests.
- [ ] Outbid notification in the room, with tests.
- [ ] Styles for pending and the outbid toast.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `bidStatus.test.ts`: one case per status, each with a different class and text | Unit (Vitest) |
| 2 | Room test: the leader changes from me to another buyer → status "outbid" and an alert toast with the new price; a room opened already outbid shows no toast | Unit (Vitest) |
| 3 | Code review: the client only shows a toast; the API has no outbid e-mail or push sender | Manual |

## Out of scope

- A notification while the buyer is outside the room (the app only watches the auction of the open room).
- Offline warning and reconnection (GPW-78).
