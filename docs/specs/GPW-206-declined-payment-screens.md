# GPW-206 — Screens of a declined payment

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila (UX/UI + Frontend) |
| Reviewer | Julián Guevara (Product Owner), Steven Morales (contract of the API) |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 |
| Jira | GPW-206; stories GPW-85, GPW-86 and GPW-89 |
| Requirements | FR-033, FR-034, FR-035, FR-045; BR-011, BR-013, BR-018, BR-019 |

## Context

When Stripe declines the charge of a winner, the web only says "No pudimos cobrar $240. Revisa tu tarjeta." (`lib/result.ts`). It gives no deadline and no way to act. This task builds what each person sees until the sale is completed or closed.

The API of GPW-85, GPW-86 and GPW-89 does not exist yet. Steven defined its contract in the spec of GPW-85, and the screens follow it. The withdrawal (GPW-87) and the next bidder (GPW-88) left the sprint: see "Later".

## Domain model (DDD)

- **Bounded context:** Payments (shown in the room, the account and the bid form).
- **Aggregate and entities touched:** none. The web only shows what the API returns.
- **Invariants this task must protect:** a declined charge has no penalty. Only the API decides the deadline and the block; the web never calculates them. The deadline is shown only to the winner.
- **Domain events consumed:** the `status` event of the auction, as today. Everybody in the room gets it, so it never has the deadline.
- **New terms:** *Recovery period*: the 24 hours a winner has to pay after a declined charge.

## Acceptance criteria

1. **Given** my charge was declined, **when** I open the room or "Mi cuenta", **then** I see the price, the date and time of the deadline, that there is no penalty, and the button "Cambiar tarjeta y pagar". **Given** several pending payments, **then** I see every purchase with its own price and deadline, and one button for all of them, because a new card pays them all.
2. **Given** that button, **when** the card form opens, **then** it says, before the button that saves the card, that the card will be charged now, and shows each purchase, its amount and the total. A purchase that is already being charged is shown as such, and is not in the total. It is the same if the form is opened from the account, without that button. The consent of Stripe says the same, instead of "only if you win".
3. **Given** that form, **when** Stripe accepts the new card, **then** the screen says that the charge is being retried, and says "Pago confirmado" only when the API does. If the new card is declined too, it shows the notice again with the same deadline. With several purchases, each one shows its own result: one can be paid and another declined.
4. **Given** the deadline passed, **then** the button is gone and the screen says that the time to pay ended and the auction closed without a sale. **Given** a page that was open at that moment, **when** I save a card, **then** the screen says that the card was saved, but it was too late to pay and nothing was charged. With several purchases, this is said only of the ones whose time ended.
5. **Given** I have a pending payment, **when** I open any room, **then** the bid button is replaced by the reason and a link to pay. If the API rejects a bid with `PAYMENT_PENDING`, the same message appears next to the form. **When** no pending payment is left, because it was confirmed or its time ended, **then** I can bid again without reloading.
6. **Given** nobody paid, **then** the room, the list and the account show the badge "Sin venta", as they do today for an auction without bids. The text is "Cerró sin venta: el pago no se completó." An auction without bids keeps its text, "Cerró sin pujas: no hubo venta."
7. **Given** criterion 6, **then** our text never names the person who did not pay and never gives the reason of the bank. The winner and the bids are public in the API today, and this task does not change it.
8. **Given** 390, 768 and 1280 px, light and dark, **then** the screens pass axe (WCAG 2.2 AA), work with the keyboard only, and the state is never told only by colour.

## Contract

The final names are in the spec of GPW-85, confirmed by Steven on 2026-12-28. Julián asked for a list instead of one purchase.

| What the web needs | Answer of the API | Criteria |
|---|---|---|
| Deadline, block and auctions to pay | `GET /api/auth/me` adds `pendingPayments`: a list of `{ auctionId, title, amount, deadline, paymentStatus }`, the nearest deadline first, empty when nothing is owed. `FAILED`: a new card pays it. `PENDING`: its new charge is in progress. If the list is not empty, the user cannot bid | 1, 2, 4, 5 |
| Retry with the new card | The API retries by itself when Stripe confirms the card (`setup_intent.succeeded`). The web does not ask for it: `cardVerified` can be `true` because of the old card. The web waits for the `status` event of each auction | 3 |
| Bid of a blocked user | `409` with the code `PAYMENT_PENDING` and `params.auctionId`, with the body of `BID_TOO_LOW` | 5 |
| Closed without a sale after a failed payment | `outcome: CLOSED_WITHOUT_SALE` with `paymentStatus: FAILED`. Without a payment, it is an auction without bids. During the 24 hours, `outcome` is `PENDING` | 4, 6 |

## Plan

- Figma first: the notice, two purchases pending, the retry, the blocked bid and the auction without a sale, on phone and desktop, light and dark.
- Reuse the card form of GPW-66 (`pages/Card.tsx`, `lib/stripe.ts`). No card data is typed anywhere else.
- `lib/result.ts` keeps being the only place that turns a result into text.
- The sample data (`api/mock`) gets the same states, so that the screens can be built and tested before the API is in QA.
- Risk: the names change in the spec of GPW-85. Only `api/types.ts`, the HTTP client and the sample data depend on them.

## Tasks

- [x] Contract confirmed by Steven
- [x] Spec approved by Julián
- [x] Figma frames linked in GPW-206
- [x] Notice of the declined charge, new card and end of the deadline
- [x] Blocked bidding
- [x] Closed without a sale
- [x] Tests and accessibility check, with the sample data
- [ ] Check in QA with the API of GPW-85 and the test card

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4, 6, 7 | Each state of the API gives its text and its buttons, for the winner, the seller and a visitor | Unit |
| 1, 2 | One and two pending payments, and one that is being charged: every purchase, amount and total is on the screen before the button | Unit, E2E |
| 3 | The full path with the sample data: accepted, declined again, and one paid while the other is declined | Unit, E2E |
| 4 | The deadline passes with the page open | Unit |
| 5 | A blocked user cannot send a bid, the error of the API shows the same message, and the block ends after the payment | Unit, E2E |
| 8 | axe in the three sizes and both themes, and keyboard only | E2E |
| 1, 3 | The test card of GPW-237, criterion 8, in QA: Stripe accepts it and declines the charge later | Manual |

## Out of scope

- The e-mail of the declined charge (GPW-85). It is in the n8n workflow of GPW-154.
- Relisting the item: an auction closed without a sale is not relisted automatically (GPW-89).
- Hiding the winner in the API.

## Later

These parts left the sprint with their stories. They need a new review before the code.

- **Withdrawal, GPW-87** (FR-036, FR-047, BR-012, PO-08, PO-14, PO-15). A winner can withdraw in the first 24 hours. A dialog shows the penalty of 10 % in dollars before confirming, and the request can be repeated without charging twice. After a declined charge the withdrawal is also possible, with no penalty. A declined penalty also blocks the bids.
- **Next bidder, GPW-88** (FR-028, FR-031, PO-13). They see that the item is theirs, for the amount of their own bid. Still to define: how the API tells the new winner and the new final price, and what they see if their own charge fails.

## Decisions of the Product Owner

Julián Guevara answered on 2026-12-28, in the reviews of this spec and of GPW-85:

1. Without GPW-88, the auction closes without a sale when the 24 hours end. It is a **temporary exception to BR-011**, which charges the next bidder.
2. The block to bid ends at that moment too. It is a **temporary exception to BR-013**, which keeps the block until the payment is settled.
3. The screen says what will be charged before the button, and shows every pending purchase (criteria 1 and 2).
