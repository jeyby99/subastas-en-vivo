# GPW-130, GPW-131 — Close auctions automatically and determine the winner

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-08 |
| Jira | GPW-130 (story GPW-81, US-23), GPW-131 (story GPW-82, US-24) |
| Requirements | US-23, US-24; ADR-0002 rule 2; Flow 02 of `docs/diagrams/gpw-32-bid-uml.md` |

## Context

An auction must close at `closesAt` even if nobody is online (US-23), and its result must be unambiguous (US-24). ADR-0002 already decides that the closing scheduler takes the same row lock as bids, so a bid and the close never run at the same time. The schema of GPW-96 already has `auctions.outcome`, `auctions.winner_bid_id` and the bid statuses `WON` and `LOST`, but nothing sets them yet. Both tasks share this spec because the winner is decided inside the closing transaction.

## Domain model (DDD)

- **Bounded context:** Bidding (closing and outcome), Realtime (status event).
- **Aggregate and entities touched:** the `Auction` aggregate and its `Bid` entities.
- **Invariants this task must protect:**
  1. An auction closes only when it is `OPEN` and the server clock has reached `closesAt`.
  2. Closing is idempotent: an auction that is already `CLOSED` is never changed again.
  3. After closing, no bid is accepted (`AUCTION_CLOSED`), already guaranteed by `Auction.requireAcceptsBid`.
  4. There is at most one winner: the single `ACCEPTED` bid (the leader) when the auction closes. The seller can never be the winner, because the seller can never bid.
  5. An auction with no bids closes without a winner and with outcome `CLOSED_WITHOUT_SALE`.
- **Domain events published:** `AuctionClosed`, after commit, sent to `/topic/auctions/{id}/status`.
- **New terms:** *Final price*: the amount of the winning bid, the auction's `currentPrice` when it closes. *Due auction*: an `OPEN` auction whose `closesAt` has passed. Both get a row in the ubiquitous-language table of `README.md`.

## Acceptance criteria

1. **Given** an `OPEN` auction whose `closesAt` has passed, **when** no request arrives, **then** within 2 seconds its `status` is `CLOSED` and its `version` has increased by 1.
2. **Given** a closed auction, **when** a buyer bids 1 second after `closesAt`, **then** the API answers `409 AUCTION_CLOSED` and stores nothing.
3. **Given** a closed auction, **when** the scheduler runs again (or two runs overlap), **then** nothing changes and no second event is published.
4. **Given** a bid holding the row lock at the moment the auction becomes due, **when** the scheduler tries to close it, **then** it waits for the bid's transaction, and the bid is decided by the server clock at the moment it took the lock.
5. **Given** an auction with bids, **when** it closes, **then** the leading `ACCEPTED` bid becomes `WON`, every other bid becomes `LOST`, `winner_bid_id` points to the winning bid, and `outcome` stays `PENDING` until the payment of GPW-133.
6. **Given** an auction with no bids, **when** it closes, **then** it has no winner and its `outcome` is `CLOSED_WITHOUT_SALE`.
7. **Given** a closed auction with a winner, **when** anyone calls `GET /api/auctions/{id}` or the list, **then** the response carries `winner` (`id`, `displayName`) and `finalPrice`, and never the winner's e-mail. While the auction is `OPEN`, both are `null`.
8. **Given** an auction that closes, **when** the transaction commits, **then** one `status` event is published on `/topic/auctions/{id}/status` with `status`, `outcome`, `winner`, `finalPrice` and `version`. If the transaction rolls back, nothing is published.

## Contract

Only additive, nullable fields, so the web app keeps working before it reads them (GPW-134 shows them on screen).

| Interface | Change |
|---|---|
| `Auction` schema (`GET /api/auctions`, `GET /api/auctions/{id}`) | Adds `outcome` (`PENDING`, `SOLD`, `CLOSED_WITHOUT_SALE`), `winner` (`{ id, displayName }` or `null`) and `finalPrice` (`Money` or `null`). `winner` and `finalPrice` are `null` unless `status` is `CLOSED` and there is a winner |
| `StatusEvent` (STOMP `/topic/auctions/{id}/status`) | Now actually published. Adds `outcome`, `winner` and `finalPrice`, with the same rules as above |
| New `AuctionOutcome` schema | `PENDING`, `SOLD`, `CLOSED_WITHOUT_SALE`. `SOLD` is set later by GPW-133 when the payment succeeds |
| `docs/api/openapi.yaml` | Updated in the code PR. Remove "closing and awarding (M4)" from the out-of-scope note |
| Database | No migration: `outcome`, `winner_bid_id` and the bid statuses `WON` / `LOST` already exist in V1 |

## Plan

Hexagonal structure of ADR-0003, inside `apps/api/src/main/java/com/liveauctions/api/auction`:

- **Domain:** add `AuctionOutcome` and an `outcome` field to `Auction`. Add `Auction.isDueAt(Instant now)` (`OPEN` and `now` not before `closesAt`). Add a `Winner` value (`id`, `displayName`) and the `finalPrice` of a closed auction.
- **Application:** new input port `CloseAuctionUseCase` with `closeDueAuctions()`. It is implemented by a new `ClosingService` that:
  1. asks `AuctionRepository` for the ids of due auctions;
  2. closes each id in its own transaction: `BidRepository.lockAuction(id)`, re-check `isDueAt(clock.instant())` (skip if not, criterion 3), then `close(...)`;
  3. after each commit, calls `AuctionEvents.auctionClosed(...)`.

  One failing auction is logged and does not stop the others.
- **Output ports:** `AuctionRepository.findDueIds(Instant now)`; a closing method on the persistence side that sets `status`, `outcome`, `winner_bid_id`, the bid statuses and `version + 1`; `AuctionEvents.auctionClosed(Auction)`.
- **Inbound adapter:** `adapter/in/scheduling/ClosingScheduler` with `@Scheduled(fixedDelayString = "${app.closing.interval:1s}")`, which only calls the use case. `@EnableScheduling` in a configuration class, with `app.closing.enabled=false` in the tests that do not need it.
- **Outbound adapters:** a JPA query on the `(status, closes_at)` index for due ids. `StompAuctionEvents.auctionClosed` publishes a `StatusEvent` record, caught and logged like `bidAccepted`.
- **Web adapter:** `AuctionResponse` gains `outcome`, `winner` and `finalPrice`. The winner's display name comes from the winning bid's user, never the e-mail.
- **Risks:**
  - *Scheduler and bid race:* covered by the shared lock and the re-check inside it.
  - *Several API replicas later:* the re-check makes overlapping runs harmless.
  - *Long lock while many auctions are due:* one short transaction per auction.

## Tasks

- [ ] Domain: `AuctionOutcome`, `Auction.outcome`, `isDueAt`, winner and final price, with unit tests
- [ ] Application: `CloseAuctionUseCase` and `ClosingService` with fake ports, with unit tests
- [ ] Persistence: due-ids query and the closing update, with an integration test (Testcontainers)
- [ ] Scheduler adapter, `@EnableScheduling` and the `app.closing.*` properties
- [ ] STOMP `StatusEvent` after commit, with a test in `RealtimeEventsTest`
- [ ] `AuctionResponse` and `docs/api/openapi.yaml` with `outcome`, `winner` and `finalPrice`
- [ ] Ubiquitous-language terms in `docs/specs/README.md`; spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Auction with `closesAt` in the past; the scheduler closes it, `status = CLOSED`, `version + 1` | Integration (Testcontainers) |
| 2 | Bid after closing gets `409 AUCTION_CLOSED`, bid count unchanged | Integration |
| 3 | `closeDueAuctions()` called twice: second call changes nothing and publishes nothing | Unit (fake ports) and integration |
| 4 | A bid transaction holds the lock; the close waits and runs after it | Integration, same style as `BiddingRulesIntegrationTest` |
| 5 | Two bidders: the leader is `WON`, the other `LOST`, `winner_bid_id` set, `outcome = PENDING`, winner is not the seller | Unit and integration |
| 6 | No bids: `CLOSED_WITHOUT_SALE`, no winner | Unit and integration |
| 7 | `GET /api/auctions/{id}`: `winner` and `finalPrice` only when `CLOSED`; no `email` field in the JSON | Web slice (`AuctionControllerTest`) |
| 8 | Status event once after commit, none on rollback | `RealtimeEventsTest` and unit test with a failing transaction |
| Demo | Auction ending in 1 minute, room open in two windows, both show the close; `mvn verify` in `apps/api` passes | Manual |

## Out of scope

- Charging the winner and setting `outcome = SOLD` or recovering a declined payment (GPW-133, Flow 03).
- Showing the closed status, final price and winner on screen (GPW-134, Joel).
- E-mail or push notifications to the winner and the seller.
- Scheduled auctions that open later (`SCHEDULED` → `OPEN`).
- A shared scheduler lock across replicas (the API runs one replica, see `infra/README.md`).

## Open questions for the Product Owner

None. Answered by the Product Owner on 2026-12-08 (review of the spec):

- With a winner, `outcome` stays `PENDING` until the payment of GPW-133, as Flow 02 says.
- The list (`GET /api/auctions`) also returns `winner` and `finalPrice`. They are additive and
  nullable, and GPW-134 needs them on the cards.
- Linking the stories (US-23, US-24) and ADR-0002 is enough while the SRS is not in the repository.
