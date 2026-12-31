# GPW-85 — Recover a declined payment in 24 hours, block bids meanwhile, or close without a sale

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| With | Jhon Ávila (screens, GPW-206) |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 ([#301](https://github.com/jeyby99/subastas-en-vivo/pull/301)) |
| Jira | GPW-85 (US-27), GPW-86 (US-28), GPW-89 (US-31) |
| Requirements | FR-033, FR-034, FR-035, FR-045; BR-011, BR-013, BR-019; Flow 03 of `docs/diagrams/gpw-32-bid-uml.md` |

## Context

Today a declined charge ends in `paymentStatus: FAILED` and nothing else happens: the winner cannot pay again, they can keep bidding, and the auction stays `PENDING` forever. This task gives the winner 24 hours to register another card, blocks their bids until then, and closes the auction without a sale if nobody pays.

The three stories share one spec because they read the same fact: *this winner owes this auction until this time*.

## Domain model (DDD)

- **Bounded context:** Payments (attempts and recovery window), Bidding (block and outcome), Accounts (`GET /api/auth/me`).
- **Aggregate and entities touched:** `PaymentAttempt` (its `recovery_deadline` column exists since GPW-133 and nobody uses it) and the `Auction` aggregate (its `outcome`).
- **Invariants this task must protect:**
  1. The deadline is set once, by the first decline. Another decline never extends it.
  2. An auction has at most one attempt in progress, so nobody pays twice.
  3. An auction with an attempt in progress is never closed without a sale.
  4. After `CLOSED_WITHOUT_SALE` no charge starts for that auction.
  5. Only the server clock decides if the window is open.
  6. A declined charge never creates a penalty.
- **Terms:** *Recovery window* and *Payment attempt* already exist in the [ubiquitous language](README.md#ubiquitous-language). New: *Pending payment*, a purchase whose charge was declined and whose auction is still `PENDING`.

## Acceptance criteria

1. **Given** a first attempt, **when** Stripe sends `payment_intent.payment_failed`, **then** the attempt becomes `FAILED`, its deadline is 24 hours later, and the purchase is in `pendingPayments` of `GET /api/auth/me` for the winner.
2. **Given** a pending payment inside its window, **when** Stripe confirms a new card of the winner, **then** the API charges that card with a new attempt, for the same amount and with its own idempotency key. `paymentStatus` goes back to `PENDING` and a `status` event is published.
3. **Given** that new attempt, **when** it succeeds, **then** the auction is `SOLD` and the purchase leaves `pendingPayments`. **When** it is declined, **then** the winner can try another card until the same deadline.
4. **Given** a winner who changed their card while the first charge was in progress, **when** that charge is declined, **then** the API charges the new card at once.
5. **Given** several pending payments of one user, **then** `pendingPayments` has all of them, the nearest deadline first. **When** they register a new card, **then** every purchase whose last charge was declined is charged. A purchase whose charge is in progress is not charged again.
6. **Given** a user with a pending payment, **when** they bid on any auction, **then** the API answers `409 PAYMENT_PENDING` with `params.auctionId`, also while a new charge is in progress. **When** they no longer have one, **then** they can bid.
7. **Given** a blocked user who repeats a bid that was accepted before the block, with the same `Idempotency-Key`, **then** the API returns the original bid, as today.
8. **Given** a window that ended with no attempt in progress, **then** the auction becomes `CLOSED_WITHOUT_SALE`, a `status` event is published, and the winner can bid again.
9. **Given** a card confirmed after the deadline, **then** the card is saved for later purchases and the old auction is not charged, even if the API has not closed it yet.
10. **Given** the public answers (the auction, the bid history and the `status` event), **then** none of them has the deadline.

## Contract

| Interface | Change |
|---|---|
| `GET /api/auth/me` | New `pendingPayments`: a list of `{ auctionId, title, amount, deadline, paymentStatus }`, empty when nothing is owed. `paymentStatus` is `FAILED` (a new card pays it) or `PENDING` (its new charge is in progress). `register` answers the same user, with an empty list |
| `POST /api/auctions/{id}/bids` | New `409 PAYMENT_PENDING` with `params.auctionId`. It is checked after the repeated bid and before the rules of the auction |
| `POST /api/payments/card-registrations` | No change. Registering a card is what starts the new charge |
| `Auction` and `StatusEvent` | No new fields. See the table below |
| `POST /api/webhooks/stripe` | No change in its answer |
| Database, next free migration | An index for the deadlines, and the declined payments of today (see Plan). No new tables or columns |
| Environment | None |

What the web sees, with the fields that exist today:

| Moment | `outcome` | `paymentStatus` | `pendingPayments` of the winner |
|---|---|---|---|
| First charge in progress | `PENDING` | `PENDING` | Without it |
| Declined, inside the window | `PENDING` | `FAILED` | The purchase, with `FAILED` |
| New charge in progress | `PENDING` | `PENDING` | The purchase, with `PENDING` |
| Paid | `SOLD` | `SUCCEEDED` | Without it |
| The window ended | `CLOSED_WITHOUT_SALE` | `FAILED` | Without it |
| Auction without bids | `CLOSED_WITHOUT_SALE` | `null` | Without it |

**For Jhon:** today `apps/web/src/lib/result.ts` shows "Cerró sin pujas" for every `CLOSED_WITHOUT_SALE`. That text is wrong for the fifth row, so the web change must reach QA before or with the API.

## Decisions

**The API starts the new charge, not the web.** The web cannot know which card is in use: `cardVerified` is already `true` because of the old one. The signed event of Stripe is the only safe moment (GPW-237, invariant 2).

**The new charge is saved in the transaction that saves the card.** If the API stops before calling Stripe, the retry of GPW-133 finds the attempt and sends it. No new queue or scheduler is needed for that.

**A charge that started in time can finish late.** If the winner registers the card one minute before the deadline and Stripe answers two minutes later, the sale is valid. Criterion 8 waits for that answer.

**The winner stays in the auction after it closes without a sale.** The bid and the winner are history, and GPW-90 needs them. The text of the web says that there was no sale.

## Plan

1. **Decline:** `ConfirmPaymentService` sets the deadline, or copies the one of the first attempt. If the card in use is not the card of that attempt, it creates the next one (criterion 4).
2. **New card:** `VerifyCardService` locks each unpaid auction, checks it again and creates the next attempt. The call to Stripe and the `status` event go after the commit, as in the first charge.
3. **End of the window:** a use case that the existing `PaymentRetryScheduler` calls. It locks the auction, checks the deadline and the last attempt again, and closes it.
4. **Block:** an output port of the `auction` module that finds the pending payments of a user. `BiddingService` calls it inside its transaction. `GET /api/auth/me` has its own port with the same query rules.
5. **Contract:** `openapi.yaml`, the mock server and the Postman collection.

Steps 1 and 2 are the first pull request, 3 the second, and 4 the third.

**Risks**

- **A charge and the end of the window at the same time.** Both lock the auction row and read again after the lock, so only one happens.
- **Payments that are already `FAILED` in QA.** They have no deadline, so they would never close. The migration gives them 24 hours from that moment. Their winners cannot bid during that day: whoever runs the QA release must know it.
- **The rows of the attempts are locked after the auction** in every path, so two events cannot wait for each other.
- **Beta with test money.** Everything stays in Stripe test mode.

## Tasks

- [ ] Contract and migration
- [ ] Deadline and new charge
- [ ] End of the window
- [ ] Block of the bids and `pendingPayments`
- [ ] Postman: a blocked bid
- [ ] `docs/quality/business-rules-matrix.md`: BR-011 and BR-013 with their temporary exceptions, and BR-019

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Signed events against PostgreSQL: decline, new card, success; and a second decline with the same deadline | Integration (Testcontainers) |
| 4, 5 | Use cases with fakes: card changed before the decline; two auctions and one card | Unit |
| 6, 7 | Bid of a blocked user, repeated bid, and a bid after paying | Unit, integration |
| 8, 9 | A fixed clock before, at and after the deadline, with and without an attempt in progress | Unit, integration |
| Invariant 2 | Two card events at the same time create one attempt | Integration |
| 10 | The answers of the auction, the history and the event have no deadline | Web, integration |
| Demo | Card `4000 0000 0000 0341` wins and is declined; then `4242 4242 4242 4242` pays | Manual, in QA |

## Out of scope

- **The e-mail of a declined charge** (GPW-85, criterion 2). It is in the n8n workflow of [GPW-154](GPW-154-n8n-emails.md#contract), only in the local stack.
- **Withdrawal and next bidder** (GPW-87 and GPW-88), which left the sprint on 2026-12-27. The block of a declined penalty goes with GPW-87.
- **The seller's notice** (GPW-89, criterion 3): the seller sees the result in the room and in their account, as with any other close. There is no list of notifications.
- **The record of payment operations** (GPW-90). This task keeps every attempt as its own row, which is what GPW-90 reads.

## Decisions of the Product Owner

Julián Guevara, 2026-12-28, in the review of [#301](https://github.com/jeyby99/subastas-en-vivo/pull/301):

1. **When the 24 hours end, the auction closes without a sale.** It is a temporary exception to BR-011, which charges the next bidder, until GPW-88 is built.
2. **The block of the bids ends at that moment too.** It is a temporary exception to BR-013, which keeps it until the payment is settled.
3. **The code does not wait for the e-mail.**
4. **`pendingPayments` is a list,** because a new card pays every declined purchase, and the person must see all of them before saving it.
