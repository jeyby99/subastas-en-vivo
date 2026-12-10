# GPW-98 — Publish price, bid and status events over STOMP after commit

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-09 |
| Jira | GPW-98, stories GPW-71 (US-13), GPW-75 (US-17) |
| Requirements | FR-010, FR-020, OBJ-01, NFR-006, NFR-007, NFR-022 |

## Context

Everyone in an auction room must see a new price at once, so nobody bids on an old one. The
API pushes each accepted bid to the connected screens over WebSocket with STOMP, as planned in
ADR-0001 and the "Realtime" part of the OpenAPI contract. An event is sent only after the bid is
committed, so a screen never shows a price that was rolled back. The spec is written after the
code, from pull request #66, merged into `dev` on 2026-12-03.

## Domain model (DDD)

- **Bounded context:** Realtime, fed by Bidding.
- **Aggregate and entities touched:** reads the `Auction` aggregate and the accepted `Bid` after the
  transaction; changes nothing.
- **Invariants this task must protect:**
  - An event leaves the server only after its transaction commits.
  - Every event carries the auction `version`, so a client can drop an older event that arrives late.
  - Only the server publishes. A client can subscribe but cannot send a price to the others.
  - A failure to publish never undoes an accepted bid.
- **Domain events published or consumed:** publishes `BidAccepted` as two messages, `price` and `bid`.
- **New terms:** none.

## Acceptance criteria

1. **Given** a client, **when** it connects to `/ws` and subscribes to
   `/topic/auctions/{id}/price` and `/topic/auctions/{id}/bids`, **then** the server accepts the
   subscription without a token, from an allowed origin.
2. **Given** two open tabs subscribed to the same auction, **when** a bid is accepted, **then** both
   receive a `price` event (`currentPrice`, `bidCount`, `leaderId`, `version`) and a `bid` event with
   the bid in the fields of the contract.
3. **Given** a bid, **then** its events are sent after the transaction commits, never inside it.
4. **Given** a retry with the same idempotency key, **then** no new event is sent.
5. **Given** a client that sends a STOMP `SEND` frame to a topic, **then** the server refuses it and
   no other client receives it.
6. **Given** the broker fails to send, **then** the bid stays accepted and the error is only logged.

## Contract

| Interface | Change |
|---|---|
| WebSocket endpoint `/ws` (STOMP) | New. Public; origins from `app.cors.allowed-origins` |
| `/topic/auctions/{id}/price` | New. `PriceEvent { type: "price", auctionId, currentPrice, bidCount, leaderId, version }` |
| `/topic/auctions/{id}/bids` | New. `BidEvent { type: "bid", auctionId, bid, version }` |
| `/topic/auctions/{id}/status` | In the contract; nothing is published until auctions close on schedule (Sprint 3) |

## Plan

| Layer | Files |
|---|---|
| Need (port out) | `auction/application/port/out/AuctionEvents.bidAccepted(Auction, Bid)` |
| Service | `BiddingService` runs the transaction and then calls `events.bidAccepted`, only when the bid is not a replay |
| Adapter | `auction/adapter/out/realtime`: `StompAuctionEvents` (`SimpMessagingTemplate`), `PriceEvent`, `BidEvent` |
| Shared | `shared/realtime/WebSocketConfiguration`: endpoint `/ws`, simple broker on `/topic`, and an interceptor that refuses `SEND` |
| Security | `SecurityConfiguration` permits `/ws/**` |

Risk: the simple broker lives in the memory of each API replica, so an event published by one
replica does not reach the clients of another. QA and PROD run one API replica until a shared broker
relay exists (#99, GPW-110; see `infra/README.md`). This was chosen over sticky sessions on the load
balancer, which still would not deliver an event to the clients of another replica.

## Tasks

- [x] STOMP endpoint and the auction events publisher (`61f74bb`).
- [x] Publish the price and the bid to subscribers after commit (`53abc02`).
- [x] Pull request #66, merged into `dev`.
- [x] One API replica in QA and PROD until the broker is shared (#99, GPW-110).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | `RealtimeEventsTest.twoOpenTabsReceiveTheNewPriceAndTheBidAfterCommit`: a real server (`RANDOM_PORT`) and two `WebSocketStompClient`s | Integration |
| 3 | `BiddingServiceTest` records whether the publisher ran inside the transaction | Unit |
| 4 | `RealtimeEventsTest.aRetryPublishesNothingNew` | Integration |
| 5 | `RealtimeEventsTest.aClientCannotPublishAFakePrice` | Integration |
| 6 | `StompAuctionEvents` catches `MessagingException` and logs a warning; read in review | Review |
| 2 | Manual check on 2026-12-03 with the room of GPW-101 against the local stack: a bid sent from outside reached the open room over STOMP, with no new HTTP request | Manual |

## Out of scope

- `status` events, which need the closing scheduler (Sprint 3).
- A broker relay shared by the replicas (Sprint 3).
- The latency targets of US-17 (95% within 1 second, 50 users for 10 minutes), pending measurement.
- STOMP through API Gateway for the Android and desktop apps: its HTTP API does not proxy WebSocket (GPW-113).

## Open questions for the Product Owner

- The load balancer of `infra/aws/live-auctions-environment.yaml` has no stickiness on the API
  target group yet. Until it does, or until the broker relay exists, should QA and PROD run one
  API replica, so that every client receives every price?
  **Answer (Steven, 2026-12-09):** yes, one API replica in QA and PROD until the broker is shared; already done in #99 (GPW-110).
