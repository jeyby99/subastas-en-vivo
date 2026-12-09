# GPW-134 — Show the closed status, final price and winner on every screen

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Steven (PR #116), 2026-12-09 |
| Jira | GPW-134, story GPW-83 (US-25) |
| Requirements | US-25 (FR-027, PO-06, PO-07); US-23 rule "the server clock decides"; contract of GPW-130/131 and GPW-133 |

## Context

When an auction closes, every open screen must show the result without reloading: that it closed, the final price and who won (US-25). GPW-130/131 (PR #113) make the server close the auction and publish a `status` event with `outcome`, `winner` and `finalPrice`; GPW-133 (PR #115) adds `paymentStatus` and moves `outcome` to `SOLD` when the payment succeeds.

The web app already receives the `status` topic, patches the TanStack Query cache and hides the bid form after `closesAt`. Today it decides "closed" with the browser clock and guesses the winner from the first bid of the history, so it can announce a winner the server has not confirmed yet, and the auction list cannot show a winner at all because it has no bid history. This task makes the screens show what the server decided.

## Domain model (DDD)

- **Bounded context:** Bidding (read side: closing and outcome), Payments (read side: payment status), Realtime (consumes the `status` event).
- **Aggregate and entities touched:** the `Auction` aggregate as the web app reads it (`status`, `outcome`, `winner`, `finalPrice`, `paymentStatus`, `version`). No change on the server.
- **Invariants this task must protect:**
  1. The result on screen (winner, final price, sold or not) comes only from the server: the `Auction` response or a `status` event. The browser clock only stops new bids.
  2. A screen never shows a winner while the server still says `OPEN`.
  3. An event whose `version` is not newer than the one on screen changes nothing (already true for `price`, kept for `status`).
  4. The winner is shown by display name only; the web app never asks for or shows an e-mail.
- **Domain events consumed:** `AuctionClosed` and the payment result of GPW-133, both as `status` events on `/topic/auctions/{id}/status`.
- **New terms:** *Closing* (screen state): the browser clock has passed `closesAt` but the server has not confirmed the close yet. Added to the ubiquitous-language table of `README.md`.

## Screen states

One function, `auctionResult(auction, now, userId)`, turns the server data into the state every screen draws:

| State | When | Badge | Bid panel (room) | Card (list) |
|---|---|---|---|---|
| Live / Ending soon | `OPEN` and before `closesAt` | *En vivo* / *Termina pronto* | Unchanged | Unchanged |
| **Closing** | `OPEN` and `closesAt` passed | *Cerrando…* | "Cerrando la subasta…", no bid form | "Cerrando…" |
| **Closed, winner, payment pending** | `CLOSED`, `winner` set, not paid | *Cerrada* | "Ganó {name} con {finalPrice}". Winner: "¡Ganaste! Pago pendiente de {finalPrice}". Seller: "Tu subasta cerró: ganó {name} con {finalPrice}" | "Precio final {finalPrice} · Ganó {name}" |
| **Payment failed** | as above and `paymentStatus = FAILED` | *Cerrada* | Winner: "No pudimos cobrar {finalPrice}. Revisa tu tarjeta." Others: as above | as above |
| **Closed without sale** | `outcome = CLOSED_WITHOUT_SALE` | *Sin venta* | "Cerró sin pujas: no hubo venta." | "Sin venta" |
| **Sold (paid)** | `outcome = SOLD` or `paymentStatus = SUCCEEDED` | *Vendida* | "Vendida a {name} por {finalPrice}". Winner: "Pago confirmado. ¡Es tuyo!" | "Vendida · {finalPrice} · {name}" |

The *Mi cuenta* page uses the same function: "Ganada", "Perdida", "Cerrando…", "Sin venta" and "Vendida" come from the server data, not from `leaderId` and the clock.

## Acceptance criteria

1. **Given** the same auction open in two windows, **when** the server closes it and publishes the `status` event, **then** both windows show the closed state, final price and winner without reloading, and neither shows a bid form.
2. **Given** an `OPEN` auction whose `closesAt` has passed on the browser clock, **when** no `status` event has arrived yet, **then** the room and the card show *Cerrando…*, the bid form is gone, and no winner or final price is shown.
3. **Given** the *Closing* state, **when** 5 seconds pass without a `status` event (the connection dropped, or the screen watches no auction over STOMP, like the list and *Mi cuenta*), **then** the app reloads that auction (room) or the list, and shows what the server answers. While the server still answers `OPEN`, it tries again 15 and 45 seconds after `closesAt`, then stops.
4. **Given** a closed auction with a winner, **when** anyone opens the room or the list, **then** they see *Cerrada*, the final price and the winner's display name; the winner sees "¡Ganaste! Pago pendiente…" and the seller sees "Tu subasta cerró…".
5. **Given** a closed auction with `outcome = CLOSED_WITHOUT_SALE`, **when** it is shown, **then** the badge is *Sin venta* and no winner or final price appears.
6. **Given** a closed auction whose payment succeeded (`outcome = SOLD` or `paymentStatus = SUCCEEDED`), **when** the `status` event arrives, **then** the badge changes to *Vendida* and the winner sees "Pago confirmado".
7. **Given** a closed auction whose payment failed, **when** the winner opens the room, **then** they see "No pudimos cobrar…"; everyone else sees the state of criterion 4.
8. **Given** a `status` event with a `version` not newer than the one on screen, **when** it arrives, **then** nothing changes.
9. **Given** the app reconnects after a drop, **when** the subscription starts again, **then** the room reloads the auction (existing resync of GPW-101) and shows the result if it closed meanwhile.
10. **Given** mock mode (`VITE_API_MODE=mock`), **when** the presenter uses *Cerrar ahora* and the new *Simular pago aprobado*, **then** every state above except *Payment failed* can be shown without the API.
11. **Given** the screens at 390, 834 and 1440 px, **when** they are compared with the Figma page *GPW-134 · Closed states*, **then** they match, and the screenshots are attached to this spec.

## Contract

No change to the API: this task reads the fields that GPW-130/131 and GPW-133 add to `docs/api/openapi.yaml`.

| Interface | Change |
|---|---|
| `apps/web/src/api/types.ts` | `Auction` and the `status` event gain `outcome` (`PENDING`, `SOLD`, `CLOSED_WITHOUT_SALE`), `winner` (`{ id, displayName }` or `null`), `finalPrice` (`number` or `null`) and `paymentStatus` (`PENDING`, `SUCCEEDED`, `FAILED`, `null`, optional until PR #115 is merged) |
| `AuctionApi` (`client.ts`) | New prototype-only `simulatePayment(auctionId)`; in `http` mode it fails like the other prototype controls |
| Screens | Room (bid panel and badge), auction list (cards and the closed section), *Mi cuenta* |
| Figma | Page *GPW-134 · Closed states* in [Live Auctions · GPW-134 Closed states](https://www.figma.com/design/oUabiCFjcQcmsrHU6mh9Wc). The team file *Live Auctions · Design System & Prototypes* is view-only for the owner of this task, so the components it needs were copied there with the same variables and styles, and extended: *Badge* (Closing, No sale, Sold), *Bid Status* (Won pending, Closed, Payment failed, Sold), *Auction Card* (optional result line) and a closed *Bid Panel*. The page can be copied into the team file later |

## Plan

All in `apps/web`:

- **Types:** the new fields in `types.ts`.
- **Result:** `auctionResult(auction, now, userId)` and its texts in `src/lib/result.ts`, with unit tests. `displayStatus` in `format.ts` gains the `closing` state for the badges and the list filter.
- **Cache:** `patchAuction` in `queries.ts` copies `outcome`, `winner`, `finalPrice` and `paymentStatus` from the `status` event. New hook `useClosingFallback` reloads an auction (or the list) when it stays in *Closing* for 5 seconds, and again at 15 and 45 seconds while the server still says `OPEN`. The room, the list and *Mi cuenta* use it; only the room receives STOMP events.
- **Screens:** `StatusBadge` and `AuctionCard` (`components/AuctionCard.tsx`), `BidPanel` (`pages/AuctionRoom.tsx`; the winner comes from `auction.winner`, not from the history), the closed section of `AuctionList.tsx`, and `Account.tsx`. Styles for the new badges and panel states in `styles/app.css`, with the existing tokens.
- **Mock:** `engine.ts` sets `outcome`, `winner` and `finalPrice` on close and publishes them in the `status` event; `simulatePayment` sets `SOLD` and `SUCCEEDED` and publishes a new `status` event. `seed.ts` gets the new fields.
- **Risks:**
  - *PR #113 not merged yet:* the code PR waits for it; until then everything is built and shown in mock mode.
  - *PR #115 not merged this sprint:* `paymentStatus` is optional, so without it the *Sold* and *Payment failed* states never appear and the rest works.
  - *Browser clock ahead of the server:* the *Closing* state covers the gap and never shows a result.

## Tasks

- [x] Figma page *GPW-134 · Closed states* (room panel for each viewer, card in four states at the three list widths)
- [x] Types and `auctionResult`, with unit tests
- [x] Cache patch of the `status` event and `useClosingFallback`, with unit tests
- [x] Badge, card, list, bid panel and *Mi cuenta*, with Testing Library tests per state
- [x] Mock engine, seed and *Simular pago aprobado*
- [x] Playwright: *Cerrar ahora* in mock mode shows the result in two pages (`apps/web/e2e/closed-status.spec.ts`)
- [x] Screenshots at 390, 834 and 1440 px in this spec
- [ ] Manual check with the local stack once #113 is merged; status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Two pages in mock mode, *Cerrar ahora* in one, both show the result | E2E (Playwright) |
| 1, 9 | Local stack (`infra/compose.local.yml`) with PR #113, auction ending in 1 minute, two windows; stop and start the API to force a reconnect | Manual |
| 2 | Room and card rendered with `OPEN` and `closesAt` in the past | Unit (Testing Library) |
| 3 | No event for 5 s: the query is invalidated; again at 15 s and 45 s while still `OPEN`; never after | Unit |
| 4, 5, 6, 7 | `auctionResult` for each state and user (winner, seller, other, signed out); room and card rendered per state | Unit (Vitest, Testing Library) |
| 8 | `applyEvent` with an old `version` leaves the cache unchanged | Unit |
| 10 | Mock engine: close with and without bids, then `simulatePayment` | Unit (`engine.test.ts`) and manual |
| 11 | Screenshots at three widths compared with Figma | Manual |

## Screenshots

Mock mode, signed in as the sample buyer. Room: the auction the buyer won (payment pending) and one won by another bidder. List: the *Cerradas recientemente* section with a closed, an unsold and a sold auction.

| Width | Room, winner | Room, other bidder won | List, closed section |
|---|---|---|---|
| 390 px | ![](GPW-134/room-won-390.png) | ![](GPW-134/room-closed-390.png) | ![](GPW-134/list-closed-390.png) |
| 834 px | ![](GPW-134/room-won-834.png) | ![](GPW-134/room-closed-834.png) | ![](GPW-134/list-closed-834.png) |
| 1440 px | ![](GPW-134/room-won-1440.png) | ![](GPW-134/room-closed-1440.png) | ![](GPW-134/list-closed-1440.png) |

Sold (after *Simular pago aprobado*) and without sale, at 1440 px:

![](GPW-134/room-sold-1440.png)

![](GPW-134/room-unsold-1440.png)

## Out of scope

- The closing, the winner and the payment on the server (GPW-130, GPW-131, GPW-133).
- The 24-hour payment recovery and offering the item to the next bidder (Flow 03).
- E-mail or push notifications (US-25 says none are sent).
- Moving the state to Zustand (GPW-135) and dark mode (GPW-143).

## Open questions for the Product Owner

- Is showing the winner's display name to everyone (as GPW-130 already returns it) right, or should other bidders see only "Cerrada" and the final price?
- Are the texts of the *Screen states* table right, in particular "Pago pendiente" for the winner before GPW-133 is live?
