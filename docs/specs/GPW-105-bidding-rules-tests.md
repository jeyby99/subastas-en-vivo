# GPW-105 — Bidding rules automated tests

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-10 |
| Jira | GPW-105 |
| Requirements | ADR-0002 (bid concurrency); bid placement of GPW-97 |

## Context

ADR-0002 fixes how a bid is placed: one bid at a time per auction under a row lock, a minimum raise, no bids from the seller or after closing, idempotent retries with an `Idempotency-Key`, and a winning bid that must belong to its auction. GPW-97 built those rules. This task proves them with automated tests that run in CI against a real PostgreSQL started by Testcontainers, so a change that breaks a rule fails the pull request.

The tests live in `apps/api/src/test/java/com/liveauctions/api/auction/`:

| Layer | Test |
|---|---|
| Domain | `domain/AuctionBiddingTest.java`, `domain/NewBidTest.java` |
| Application | `application/BiddingServiceTest.java` |
| Web | `adapter/in/web/BidControllerTest.java` |
| Persistence (PostgreSQL, Testcontainers) | `adapter/out/persistence/BiddingPersistenceTest.java`, `adapter/out/persistence/BiddingRulesIntegrationTest.java` |

## Domain model (DDD)

- **Bounded context:** Bidding
- **Aggregate and entities touched:** `Auction` (aggregate root) and `Bid` (entity inside `Auction`). The tests read them; they do not change them.
- **Invariants this task must protect:**
  - A bid is accepted only while the auction is `OPEN` and before `closesAt` on the server clock.
  - A bid must be at least `currentPrice + minimumRaise`; the first bid may equal the starting price.
  - The seller cannot bid on their own auction (`SELLER_CANNOT_BID`).
  - Two bids are never accepted at the same price, and `currentPrice` is always the highest accepted bid.
  - A retried request with the same bidder and `Idempotency-Key` never creates a second bid.
- **Domain events published or consumed:** None in Sprint 2. A bid on a closed auction raises `AuctionClosedException` (error `AUCTION_CLOSED`); there is no `AuctionClosed` domain event in Sprint 2 (closing on schedule is Sprint 3).

## Acceptance criteria

1. **Given** the pull request checks, **when** the job `API - build and tests (Maven)` runs, **then** every rule of ADR-0002 is checked against PostgreSQL in Docker (Testcontainers) by `BiddingRulesIntegrationTest`:
   - a bid after `closesAt` and a bid on a closed auction are rejected and not saved (`aBidAfterTheClosingTimeIsRejectedAndNotSaved`, `aBidOnAClosedAuctionIsRejectedEvenBeforeItsClosingTime`);
   - the seller cannot bid (`theSellerCannotBidOnTheirOwnAuction`);
   - a bid below `currentPrice + minimumRaise` is rejected (`aBidBelowTheCurrentPricePlusTheMinimumRaiseIsRejected`);
   - two bidders with the same key do not collide (`twoBiddersWithTheSameIdempotencyKeyDoNotCollide`);
   - the winning bid must belong to the same auction (`theWinningBidMustBelongToTheSameAuction`).
2. **Given** an open auction and 20 buyers who bid at the same moment on four price levels (five buyers per level), **when** the bids run in parallel, **then** no price level has more than one accepted bid, the highest level (135) is accepted exactly once, `currentPrice` ends at 135 and the auction `version` grows by one per accepted bid (`twentyParallelBidsOnFourPriceLevelsAcceptAtMostOnePerLevel`).
3. **Given** a bid already accepted, **when** the same bidder sends it again with the same `Idempotency-Key`, **then** the API returns the original bid as a replay and no second bid is saved (`BiddingPersistenceTest`, `BiddingServiceTest`); **and** a direct insert of a second bid with the same bidder and key is rejected by the database (`theDatabaseRejectsASecondBidWithTheSameBidderAndKey`).

**Why "at most one" in criterion 2.** Jira says "exactly one accepted per price level". The lock makes the bids run one after another in an order the test cannot fix. If a 135 bid runs first, every lower bid is then too low and is rejected, so the lower levels end with zero accepted bids. What the rule guarantees is that no level ever gets two accepted bids and the highest level always gets exactly one, and that is what the test asserts.

## Contract

| Interface | Change |
|---|---|
| `apps/api/src/test/java/com/liveauctions/api/auction/domain/` | `AuctionBiddingTest`, `NewBidTest`: the rules on the aggregate, without a database |
| `apps/api/src/test/java/com/liveauctions/api/auction/application/` | `BiddingServiceTest`: placement and replay in the service |
| `apps/api/src/test/java/com/liveauctions/api/auction/adapter/in/web/` | `BidControllerTest`: HTTP status and error codes of `POST /api/auctions/{id}/bids` |
| `apps/api/src/test/java/com/liveauctions/api/auction/adapter/out/persistence/` | `BiddingPersistenceTest`, `BiddingRulesIntegrationTest`: the rules and the constraints against PostgreSQL 17 |

No production code changes.

## Plan

- Keep the domain and service tests fast and without a database.
- Run every rule that depends on the lock or on a database constraint against PostgreSQL through Testcontainers.
- Run the whole suite with Maven in CI (`./mvnw -B verify` in the job `API - build and tests (Maven)`).

## Tasks

- [x] Domain and service tests (`AuctionBiddingTest`, `NewBidTest`, `BiddingServiceTest`).
- [x] Web, persistence and integration tests (`BidControllerTest`, `BiddingPersistenceTest`, `BiddingRulesIntegrationTest`).
- [x] The suite passes locally and in CI: the job `API - build and tests (Maven)` is green on `dev`.
- [ ] Review by Jhon and approval by the Product Owner.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `./mvnw -B verify` in `apps/api` (Docker running), or the CI job `API - build and tests (Maven)`; the six tests listed pass | Integration (Testcontainers) |
| 2 | `twentyParallelBidsOnFourPriceLevelsAcceptAtMostOnePerLevel` passes | Integration, concurrency |
| 3 | The replay tests in `BiddingPersistenceTest` and `BiddingServiceTest`, and `theDatabaseRejectsASecondBidWithTheSameBidderAndKey`, pass | Unit, integration |

## Out of scope

- Closing auctions on schedule and choosing the winner (Sprint 3, GPW-81 and GPW-82).
- Payments, withdrawals and the next eligible bidder (PO-15).
- Load and performance tests beyond the 20 parallel bids.

## Open questions for the Product Owner

None. Answered on 2026-12-04: no more edge cases are required; the two closing-time tests are enough for Sprint 2.
