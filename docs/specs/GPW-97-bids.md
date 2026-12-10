# GPW-97 — Implement bid placement with row lock, eligibility rules and idempotency (ADR-0002)

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Steven |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-09 |
| Jira | GPW-97, stories GPW-72 (US-14), GPW-73 (US-15), GPW-74 (US-16) |
| Requirements | FR-011 to FR-019, BR-001 to BR-006, BR-016, NFR-003, NFR-005, NFR-020, UC-03 (A1 to A5) |

## Context

Bidding is the core of the product. Two buyers can bid on the same auction at the same moment,
and the price must stay trustworthy: one winner per price, no bids after closing and no bids from
the seller. ADR-0002 decided how: lock the auction row, check the rules again inside the lock and
save the bid and the new price in one transaction. This task builds that in `apps/api`, with the
same rules as the Sprint 1 mock (`apps/web/src/api/mock/engine.ts`). The spec is written after the
code, from pull request #65, merged into `dev` on 2026-12-03.

## Domain model (DDD)

- **Bounded context:** Bidding.
- **Aggregate and entities touched:** aggregate root `Auction` and its `Bid` entities. Value object
  `NewBid` (amount and idempotency key).
- **Invariants this task must protect** (ADR-0002 and the invariants in `README.md`):
  1. A bid is accepted only while the auction is `OPEN` and before `closesAt` on the server clock.
  2. A bid is at least `currentPrice + minimumRaise`; the first bid may equal the starting price.
  3. The seller cannot bid on their own auction.
  4. One bid is accepted per price: a bid that waited for the lock is checked against the new price.
  5. A retry with the same idempotency key returns the first bid and never saves a second one.
- **Domain events published or consumed:** `BidAccepted` is published after commit by GPW-98.
- **New terms:** *idempotency key*, the value a client sends with a bid so that a retry is
  recognised. Unique per auction and bidder.

## Acceptance criteria

1. **Given** an open auction at $100 with no bids, **when** a buyer bids $100, **then** the API
   answers `201` and the bid is `ACCEPTED`.
2. **Given** a current price of $100 after a bid, **when** a buyer bids $104, **then** the API answers
   `409 BID_TOO_LOW` with `params.minimum = 105`; a bid of $105 is accepted.
3. **Given** a new accepted bid, **then** the previous leader's bid becomes `OUTBID`, and the price,
   the bid count, the leader and the `version` of the auction change in the same transaction.
4. **Given** an auction that is closed or whose `closesAt` has passed on the server clock, **when** a
   bid arrives, **then** the API answers `409 AUCTION_CLOSED`, even if its status still says `OPEN`.
5. **Given** the seller of the auction, **when** they bid, **then** the API answers
   `403 SELLER_CANNOT_BID`.
6. **Given** no token, **then** bidding answers `401`; **given** no `BUYER` role, **then** `403`.
7. **Given** a bid already saved, **when** the same buyer sends it again with the same
   `Idempotency-Key`, **then** the API answers `200` with the first bid and saves nothing new.
8. **Given** a request without `Idempotency-Key`, or an amount that is not positive or has more than
   two decimals, **then** the API answers `400 VALIDATION_ERROR`.
9. **Given** ten parallel bids of the same amount, **then** exactly one is accepted.
10. **Given** any visitor, **when** they call `GET /api/auctions/{id}/bids`, **then** the API lists the
    bids, newest first; an unknown auction answers `404 NOT_FOUND`.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auctions/{id}/bids` | New. Role `BUYER`, header `Idempotency-Key` (1 to 100 characters), body `{ "amount": … }`. `201` new bid, `200` replay; `400`, `401`, `403`, `404`, `409` |
| `GET /api/auctions/{id}/bids` | New. Public. List of `Bid`, newest first |
| Error codes | `BID_TOO_LOW` (with `params.minimum`), `AUCTION_CLOSED`, `SELLER_CANNOT_BID` |

## Plan

Order of a bid, all inside one transaction (`Transactions` port, `SpringTransactions` adapter):

1. Lock the auction row: `AuctionJpaRepository.lockById`, `@Lock(PESSIMISTIC_WRITE)`, which is
   `SELECT … FOR UPDATE` on the auction only (no join fetch, so the seller row is not locked).
2. Look for a retry with the same key; if found, return it as a replay.
3. Check the rules in the domain: `Auction.requireAcceptsBid` (closed, seller, too low).
4. Accept: mark the leader `OUTBID`, insert the new bid, and `applyBid` updates price, count,
   leader and version.

| Layer | Files |
|---|---|
| Domain | `Auction.minimumBid`, `isOpenAt`, `requireAcceptsBid`; `Bid`, `BidStatus`, `NewBid` and the exceptions |
| Use cases | `PlaceBidUseCase`, `BidHistoryUseCase`; `BiddingService` |
| Needs | `BidRepository`, `Transactions` |
| Adapters | `BidController`, `BidPersistenceAdapter`, `BidJpaRepository`, `BidEntity`, `SpringTransactions` |

## Tasks

- [x] Bidding rules in the auction domain (`2a89945`).
- [x] Place-bid use case with its ports (`58c52e1`).
- [x] Row lock and bids saved in PostgreSQL (`cda0574`).
- [x] Bid endpoints with the contract errors (`72d4a18`).
- [x] Pull request #65, merged into `dev`.
- [x] Integration tests of every ADR-0002 rule against PostgreSQL, by Steven in GPW-105 (pull request #81).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | `AuctionBiddingTest`, `BidControllerTest.aLowBidTellsTheMinimum`, `BiddingRulesIntegrationTest.aBidBelowTheCurrentPricePlusTheMinimumRaiseIsRejected` | Unit, integration |
| 3, 10 | `BiddingPersistenceTest.aNewBidOutbidsTheLeaderAndTheHistoryListsTheNewestFirst` | Integration (Testcontainers) |
| 4 | `BiddingRulesIntegrationTest.aBidAfterTheClosingTimeIsRejectedAndNotSaved`, `aBidOnAClosedAuctionIsRejectedEvenBeforeItsClosingTime` | Integration |
| 5 | `BidControllerTest.theSellerCannotBidOnTheirOwnAuction`, `BiddingRulesIntegrationTest.theSellerCannotBidOnTheirOwnAuction` | Integration |
| 6 | `BidControllerTest.needsATokenAndTheBuyerRole` | Integration |
| 7 | `BiddingPersistenceTest.aRetryReturnsTheOriginalBidWithoutSavingAnother`, `BiddingServiceTest`, `BiddingRulesIntegrationTest.theDatabaseRejectsASecondBidWithTheSameBidderAndKey` | Integration, unit |
| 8 | `NewBidTest`, `BidControllerTest.aMissingIdempotencyKeyIsAValidationError` | Unit, integration |
| 9 | `BiddingPersistenceTest.tenParallelBidsOfTheSameAmountAcceptExactlyOne` (10 threads and a `CountDownLatch`), `BiddingRulesIntegrationTest.twentyParallelBidsOnFourPriceLevelsAcceptAtMostOnePerLevel` | Integration |
| All | Manual check on 2026-12-03 with the web app of GPW-101 against the local stack: a bid from the room answered `201` and the history showed it | Manual |

## Out of scope

- Rejecting bids from users without a verified card (US-15 criterion 3): cards come with Payments in Sprint 3.
- A limit of 10 bids per minute per user (OWASP A06, backlog).
- The load test of 1,000 concurrent bids (US-16 criterion 4) and the 1-second target (NFR-005).
- Closing auctions, winners and the `WON` and `LOST` statuses (Sprint 3).

## Open questions for the Product Owner

- `GET /api/auctions/{id}/bids` is public and returns each bid's `bidderId` and `idempotencyKey`
  (finding of the GPW-112 check). They cannot be used to replay a bid, but other users do not need
  them. Should the public history hide them in Sprint 3?
