# GPW-80 — Keep a record of every bid and every payment operation

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 ([#302](https://github.com/jeyby99/subastas-en-vivo/pull/302)) |
| Jira | GPW-80 (US-22), GPW-90 (US-32) |
| Requirements | FR-037, FR-038; NFR-013, NFR-017, NFR-018; UC-07 |

## Context

The team must be able to explain any price, winner or payment. Most of the record already exists:

| Operation | Where it is today | Missing |
|---|---|---|
| Accepted bid | `bids`: user, amount, time. No endpoint changes or deletes it | Nothing |
| Winner | `auctions.winner_bid_id`, a foreign key to a bid of the same auction | Nothing |
| Charge and decline | `payment_attempts`: bid (and so the user), amount, status, times and the id of Stripe | Nothing |
| **Rejected bid** | **Nowhere.** The transaction is undone and only the bidder sees the reason | A record |

So this task adds one table, and the queries that answer the questions of an audit.

## Domain model (DDD)

- **Bounded context:** Bidding. Payments does not change.
- **Aggregate and entities touched:** none. A rejected bid never becomes part of the `Auction` aggregate.
- **Invariants this task must protect:**
  1. A rejected bid never changes an auction, and never appears in the public history.
  2. A failure of the record never changes the answer that the bidder gets.
  3. The record has no card data, e-mail or IP address.
- **New terms:** *Rejected bid*: a bid with a valid amount that broke a rule of the auction. It is a record, not a `Bid`.

## Acceptance criteria

1. **Given** a bid rejected with `BID_TOO_LOW`, `AUCTION_CLOSED` or `SELLER_CANNOT_BID`, **then** a row has the user, the auction, the amount, the server time and that code. The bidder gets the same answer as today.
2. **Given** that the record cannot be saved, **then** the bidder gets the same answer, and the API log has one error line.
3. **Given** an accepted bid, or the repeat of one, **then** no rejected bid is saved.
4. **Given** a rejected bid, **then** `GET /api/auctions/{id}/bids` does not show it.
5. **Given** an accepted bid, **then** no operation of the API can modify its amount, user or time, or delete it.
6. **Given** a closed auction, **then** the query of the winner returns its highest accepted bid, and it is the one in `winner_bid_id`.
7. **Given** any charge or decline, **then** the query of the payments returns its user, amount, type and result, and no card data.

## Contract

| Interface | Change |
|---|---|
| API | None. The record is for the technical team, who read it with SQL |
| Database, next free migration | `rejected_bids` (`id`, `auction_id`, `user_id`, `amount`, `reason`, `created_at`), with an index on `auction_id` and `created_at` |
| Documentation | `docs/quality/audit-queries.md`: the bids of an auction (accepted and rejected), its winner, and its payments |

## Decisions

**A table, not a log line.** The logs of the instances are kept for 14 days (GPW-127), and the story proposes 90. The table is in the database and in its backups.

**Saved after the rejection, in its own transaction.** The transaction of the bid is undone when a rule fails, so a row saved inside it would disappear. It also means that the lock of the auction is already free.

**What is not recorded, and why**

- **A request without a valid amount** (`400`) or for an auction that does not exist (`404`): it is not a bid.
- **A bid stopped by the request limit** (`429`): it is rejected before its amount is read. The `RATE_LIMITED` line has the user and the path. It also means that one user cannot add more than 10 rows a minute.

**Nothing is deleted.** The rows stay while the database exists, which is more than 90 days, so there is no cleaning job. It is reviewed if the platform stays online after the beta.

## Plan

1. Migration and output port `RejectedBids`, with its SQL adapter.
2. `BiddingService.place` catches the three rule exceptions, saves the record and throws the same exception again.
3. The code `PAYMENT_PENDING` of GPW-85 (#301) uses the same path when it exists.
   `RejectedBids` stays as an output port: the document copy of GPW-149 listens to the same moment without another change in `BiddingService`.
4. The page with the queries.

**Order:** the code goes after #257, #258 and #260, because GPW-229 also has a migration and Flyway does not accept a lower number later.

## Tasks

- [ ] Migration, port and adapter
- [ ] Record in `BiddingService`
- [ ] Page with the audit queries

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Use case with fakes: each reason, a record that fails, an accepted and a repeated bid | Unit |
| 1, 4 | A low bid against PostgreSQL: one row, and the history without it | Integration (Testcontainers) |
| 5 | The contract has no `PUT`, `PATCH` or `DELETE` for bids | Contract test |
| 6, 7 | The queries of the page, run on an auction that closed and was paid | Integration |

## Out of scope

- A screen for the staff (GPW-146).
- The penalty as a type of payment operation. It is added with the withdrawal (GPW-87).
- The reason that the bank gave for a decline. Stripe shows it, and `provider_reference` finds the payment there.

## Decisions of the Product Owner

Julián Guevara, 2026-12-28, in the review of [#302](https://github.com/jeyby99/subastas-en-vivo/pull/302):

1. **The records are kept for at least 90 days.** Nothing is deleted.
2. **These rows are the record that counts.** The collection of GPW-149 (MongoDB) is a copy for reading the story of an auction.
3. **Order:** after GPW-85, GPW-86 and GPW-89.
