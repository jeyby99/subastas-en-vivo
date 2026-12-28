# GPW-206 — Screens of a declined payment

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Ávila (UX/UI + Frontend) |
| Reviewer | Julián Guevara (Product Owner), Steven Morales (contract of the API) |
| Approved by (Product Owner) and date | |
| Jira | GPW-206; stories GPW-85 to GPW-89 |
| Requirements | FR-028, FR-033 to FR-036, FR-045, FR-047; BR-011, BR-012, BR-013, BR-018; PO-08, PO-13 to PO-15 |

## Context

When Stripe declines the charge of a winner, the web only says "No pudimos cobrar $240. Revisa tu tarjeta." (`lib/result.ts`). It gives no deadline and no way to act. This task builds what each person sees until the sale is completed or closed.

**It depends on the API of Steven, which does not exist yet.** This draft fixes the screens and lists what they need from the API, so that both sides agree before the code.

## Domain model (DDD)

- **Bounded context:** Payments (shown in the room, the account and the bid form).
- **Aggregate and entities touched:** none. The web only shows what the API returns.
- **Invariants this task must protect:** a declined charge is not a withdrawal and has no penalty. Only the API decides the deadline, the penalty and the block. The web never calculates them.
- **Domain events consumed:** the `status` event of the auction, as today.
- **New terms:** *Recovery period*: the 24 hours a winner has to pay after a declined charge. *Withdrawal*: the winner gives up the purchase and accepts the penalty of 10 %.

## Acceptance criteria

1. **Given** my charge was declined, **when** I open the room or "Mi cuenta", **then** I see the price, the date and time of the deadline, that there is no penalty, and the button "Cambiar tarjeta y pagar".
2. **Given** that button, **when** Stripe accepts the new card, **then** the screen says that the charge is being retried, and shows "Pago confirmado" only when the API does.
3. **Given** the deadline passed, **then** the button is gone and the screen says that the purchase went to the next bidder or closed without a sale, as the API returns.
4. **Given** I owe a declined charge or penalty, **when** I open any room, **then** the bid button is replaced by the reason and a link to pay. If the API rejects a bid for that reason, the same message appears next to the form.
5. **Given** I won less than 24 hours ago and my charge was not declined, **when** I choose "Desistir de la compra", **then** a dialog shows the penalty in dollars and asks me to confirm. Nothing is sent before that.
6. **Given** I am the next bidder and I was charged, **then** I see that the item is mine, for the amount of my own bid.
7. **Given** nobody paid, **then** the room, the list and the account say "Cerrada sin venta", and the seller sees why. The seller never sees the name of who did not pay nor the reason of the bank.
8. **Given** 390, 768 and 1280 px, light and dark, **then** the screens pass axe (WCAG 2.2 AA), work with the keyboard only, and the state is never told only by colour.

## Contract

Proposal for Steven. The names are his decision; the web needs the data.

| What the web needs | Used in |
|---|---|
| Deadline of the recovery period, visible only to the winner | Criteria 1 and 3 |
| A way to retry the charge with the new card, or the confirmation that saving the card retries it | Criterion 2 |
| If the user is blocked, and the auction to pay, in `GET /api/auth/me` | Criterion 4 |
| An error code of its own for a bid of a blocked user | Criterion 4 |
| If the user can withdraw, until when, and the penalty in dollars | Criterion 5 |
| The withdrawal, which can be repeated without charging twice | Criterion 5 |
| A final result for "closed without a sale after a failed payment", in the auction and in its `status` event | Criteria 3 and 7 |

## Plan

- Figma first: the five states on phone and desktop, light and dark.
- Reuse the card form of GPW-66 (`pages/Card.tsx`, `lib/stripe.ts`). No card data is typed anywhere else.
- `lib/result.ts` keeps being the only place that turns a result into text.
- The sample data (`api/mock`) gets the same states, so that the screens can be built and tested before the API is in QA.
- Risk: the contract changes after the screens are built. The code starts when Steven agrees to the table above.

## Tasks

- [ ] Contract agreed with Steven and spec approved by Julián
- [ ] Figma frames linked in GPW-206
- [ ] Notice of the declined charge and new card
- [ ] Blocked bidding
- [ ] Withdrawal with its penalty
- [ ] Next bidder and closed without a sale
- [ ] Tests and accessibility check

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 6, 7 | Each state of the API gives its text and its buttons, for the winner, the next bidder, the seller and a visitor | Unit |
| 2, 5 | The full path with the sample data; a double click sends one request | Unit, E2E |
| 4 | A blocked user cannot send a bid, and the error of the API shows the same message | Unit, E2E |
| 8 | axe in the three sizes and both themes, and keyboard only | E2E |
| 1, 2 | Stripe test card that is declined, in QA | Manual |

## Out of scope

- The e-mail of the declined charge (GPW-85), which the API sends.
- Relisting the item: an auction closed without a sale is not relisted automatically (GPW-89).

## Open questions for the Product Owner

1. The sprint ends on 4 January and the API is not started. Does this task stay in Sprint 5, or only the notice with the deadline and the new card (criteria 1 to 3)?
2. Does the next bidder have to see that somebody else did not pay, or only that the item is theirs?
