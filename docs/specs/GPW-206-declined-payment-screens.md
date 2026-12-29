# GPW-206 — Screens of a declined payment

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Ávila (UX/UI + Frontend) |
| Reviewer | Julián Guevara (Product Owner), Steven Morales (contract of the API) |
| Approved by (Product Owner) and date | |
| Jira | GPW-206; stories GPW-85, GPW-86 and GPW-89 |
| Requirements | FR-033, FR-034, FR-035, FR-045; BR-011, BR-013, BR-018, BR-019 |

## Context

When Stripe declines the charge of a winner, the web only says "No pudimos cobrar $240. Revisa tu tarjeta." (`lib/result.ts`). It gives no deadline and no way to act. This task builds what each person sees until the sale is completed or closed.

The API of GPW-85, GPW-86 and GPW-89 does not exist yet. Steven proposed its contract in the review of this spec, and the screens follow it. The withdrawal (GPW-87) and the next bidder (GPW-88) left the sprint: see "Later".

## Domain model (DDD)

- **Bounded context:** Payments (shown in the room, the account and the bid form).
- **Aggregate and entities touched:** none. The web only shows what the API returns.
- **Invariants this task must protect:** a declined charge has no penalty. Only the API decides the deadline and the block; the web never calculates them. The deadline is shown only to the winner.
- **Domain events consumed:** the `status` event of the auction, as today. Everybody in the room gets it, so it never has the deadline.
- **New terms:** *Recovery period*: the 24 hours a winner has to pay after a declined charge.

## Acceptance criteria

1. **Given** my charge was declined, **when** I open the room or "Mi cuenta", **then** I see the price, the date and time of the deadline, that there is no penalty, and the button "Cambiar tarjeta y pagar".
2. **Given** that button, **when** Stripe accepts the new card, **then** the screen says that the charge is being retried, and says "Pago confirmado" only when the API does. If the new card is declined too, it shows the notice again with the same deadline.
3. **Given** the deadline passed, **then** the button is gone and the screen says that the time to pay ended and the auction closed without a sale. **Given** a page that was open at that moment, **when** I save a card, **then** the screen says that the card was saved, but it was too late to pay and nothing was charged.
4. **Given** I have a pending payment, **when** I open any room, **then** the bid button is replaced by the reason and a link to pay. If the API rejects a bid with `PAYMENT_PENDING`, the same message appears next to the form. **When** the payment is confirmed or the block ends, **then** I can bid again without reloading.
5. **Given** nobody paid, **then** the room, the list and the account show the badge "Sin venta", as they do today for an auction without bids. The text is "Cerró sin venta: el pago no se completó." An auction without bids keeps its text, "Cerró sin pujas: no hubo venta."
6. **Given** criterion 5, **then** our text never names the person who did not pay and never gives the reason of the bank. The winner and the bids are public in the API today, and this task does not change it.
7. **Given** 390, 768 and 1280 px, light and dark, **then** the screens pass axe (WCAG 2.2 AA), work with the keyboard only, and the state is never told only by colour.

## Contract

Proposed by Steven in the review of 28 December. The final names are in his spec of GPW-85.

| What the web needs | Answer of the API | Criteria |
|---|---|---|
| Deadline, block and auction to pay | `GET /api/auth/me` adds `pendingPayment`: `null`, or `{ auctionId, title, amount, deadline }`. If it is not `null`, the user cannot bid | 1, 3, 4 |
| Retry with the new card | The API retries by itself when Stripe confirms the card (`setup_intent.succeeded`). The web does not ask for it: `cardVerified` can be `true` because of the old card. The web waits for the `status` event | 2 |
| Bid of a blocked user | `409` with the code `PAYMENT_PENDING` and `params.auctionId`, with the body of `BID_TOO_LOW` | 4 |
| Closed without a sale after a failed payment | `outcome: CLOSED_WITHOUT_SALE` with `paymentStatus: FAILED`. Without a payment, it is an auction without bids. During the 24 hours, `outcome` is `PENDING` | 3, 5 |

## Plan

- Figma first: the notice, the retry, the blocked bid and the auction without a sale, on phone and desktop, light and dark.
- Reuse the card form of GPW-66 (`pages/Card.tsx`, `lib/stripe.ts`). No card data is typed anywhere else.
- `lib/result.ts` keeps being the only place that turns a result into text.
- The sample data (`api/mock`) gets the same states, so that the screens can be built and tested before the API is in QA.
- Risk: the names change in the spec of GPW-85. Only `api/types.ts`, the HTTP client and the sample data depend on them.

## Tasks

- [x] Contract proposed by Steven
- [ ] Spec approved by Julián
- [ ] Figma frames linked in GPW-206
- [ ] Notice of the declined charge, new card and end of the deadline
- [ ] Blocked bidding
- [ ] Closed without a sale
- [ ] Tests and accessibility check

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 5, 6 | Each state of the API gives its text and its buttons, for the winner, the seller and a visitor | Unit |
| 2 | The full path with the sample data: accepted, and declined again | Unit, E2E |
| 3 | The deadline passes with the page open | Unit |
| 4 | A blocked user cannot send a bid, the error of the API shows the same message, and the block ends after the payment | Unit, E2E |
| 7 | axe in the three sizes and both themes, and keyboard only | E2E |
| 1, 2 | The test card of GPW-237, criterion 8, in QA: Stripe accepts it and declines the charge later | Manual |

## Out of scope

- The e-mail of the declined charge (GPW-85), which the API sends.
- Relisting the item: an auction closed without a sale is not relisted automatically (GPW-89).
- Hiding the winner in the API.

## Later

These parts left the sprint with their stories. They need a new review before the code.

- **Withdrawal, GPW-87** (FR-036, FR-047, BR-012, PO-08, PO-14, PO-15). A winner can withdraw in the first 24 hours. A dialog shows the penalty of 10 % in dollars before confirming, and the request can be repeated without charging twice. After a declined charge the withdrawal is also possible, with no penalty. A declined penalty also blocks the bids.
- **Next bidder, GPW-88** (FR-028, FR-031, PO-13). They see that the item is theirs, for the amount of their own bid. Still to define: how the API tells the new winner and the new final price, and what they see if their own charge fails.

## Open questions for the Product Owner

1. Without GPW-88, does the auction close without a sale when the 24 hours end? Steven and Joel propose it. It would be a **temporary exception to BR-011**, which charges the next bidder. Criterion 3 assumes yes.
2. Does the block to bid end at that moment too? Steven recommends it for this sprint, because the API has no way to pay an auction that is already closed. It would be an exception to BR-013, which keeps the block until the payment is settled. Criterion 4 assumes yes.
