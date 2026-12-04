# GPW-105 — Bidding rules automated tests

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven Morales |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-105 |
| Requirements | Bidding bounded context invariants & business rules (`docs/specs/README.md`, ADR-0002) |

## Context

The Bidding bounded context enforces strict domain invariants around auction lifecycle timing, minimum bid increments (`minimumRaise`), seller restrictions (`SELLER_CANNOT_BID`), concurrency/idempotency, and persistence. Automated unit, controller, persistence, and integration tests under `apps/api/src/test/java/com/liveauctions/api/auction/` verify these rules without regressions.

## Domain model (DDD)

- **Bounded context:** Bidding
- **Aggregate and entities touched:** `Auction` (aggregate root) and `Bid` (entity inside `Auction`)
- **Invariants this task must protect:**
  - Bids are accepted only while the auction is `OPEN` and before `closesAt` on the server clock.
  - A bid must be at least `currentPrice + minimumRaise`, except the first bid which may equal the starting price.
  - A seller cannot place bids on their own auction (`SELLER_CANNOT_BID`).
  - Concurrent bids at the same price are resolved deterministically under transactional locking (`ADR-0002`), and `currentPrice` updates to the latest accepted bid.
  - Domain state transitions and bid persistence remain consistent across service, controller, and repository layers.
- **Domain events published or consumed:** Verifies behavior around `BidAccepted` and `AuctionClosed` transitions/outcomes.

## Acceptance criteria

1. **Given** an auction that is closed or past `closesAt`, **when** a bid is submitted, **then** the bid is rejected according to the auction timing/status rules.
2. **Given** an active auction with a current price and `minimumRaise`, **when** a bid is below the required amount (or a valid bid meets `currentPrice + minimumRaise`, or a first bid equals the starting price), **then** the test suite asserts rejection or acceptance as specified.
3. **Given** the seller of an auction, **when** the seller attempts to bid on their own auction, **then** the attempt is rejected (`SELLER_CANNOT_BID`).
4. **Given** concurrent or sequential bids across service, controller, and persistence layers, **when** the auction test suite runs, **then** `AuctionBiddingTest`, `NewBidTest`, `BiddingServiceTest`, `BidControllerTest`, `BiddingPersistenceTest`, and `BiddingRulesIntegrationTest` pass reliably.

## Contract

| Interface | Change |
|---|---|
| `apps/api/src/test/java/com/liveauctions/api/auction/AuctionBiddingTest.java` | Tests auction bidding rules and aggregate behavior |
| `apps/api/src/test/java/com/liveauctions/api/auction/NewBidTest.java` | Tests new bid validation and acceptance rules |
| `apps/api/src/test/java/com/liveauctions/api/auction/BiddingServiceTest.java` | Unit tests for bidding application service logic |
| `apps/api/src/test/java/com/liveauctions/api/auction/BidControllerTest.java` | Web/controller layer tests for bid endpoints and error responses |
| `apps/api/src/test/java/com/liveauctions/api/auction/BiddingPersistenceTest.java` | Persistence/repository tests for `Auction` and `Bid` state |
| `apps/api/src/test/java/com/liveauctions/api/auction/BiddingRulesIntegrationTest.java` | End-to-end/integration tests covering bidding rules and concurrency/locking |

## Plan

- Review and maintain automated test coverage across `AuctionBiddingTest`, `NewBidTest`, and `BiddingServiceTest`.
- Verify HTTP contract/error handling in `BidControllerTest` and state persistence in `BiddingPersistenceTest`.
- Validate integrated auction flows and invariants in `BiddingRulesIntegrationTest`.

## Tasks

- [x] Implement/organize bidding unit and domain tests (`AuctionBiddingTest`, `NewBidTest`, `BiddingServiceTest`).
- [x] Implement/organize controller, persistence, and integration tests (`BidControllerTest`, `BiddingPersistenceTest`, `BiddingRulesIntegrationTest`).
- [ ] Ensure full test suite execution passes cleanly in local and CI runs.
- [ ] Reviewer and Product Owner review and approval.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Execute `AuctionBiddingTest`, `NewBidTest`, `BiddingServiceTest`, and `BidControllerTest` | Unit / Controller |
| 4 | Execute `BiddingPersistenceTest` and `BiddingRulesIntegrationTest` via Gradle/Maven test runner | Persistence / Integration |

## Out of scope

- Payment recovery windows (`PaymentAttempt.recoveryDeadline`), voluntary `Withdrawal` penalties, or next-eligible-bidder selection (`PO-15`) covered in Payments / later flows.
- Load/benchmark tuning beyond functional correctness of the bidding test suite.

## Open questions for the Product Owner

- Are any additional edge cases (such as last-second clock boundary assertions) required before marking this spec `Approved`?