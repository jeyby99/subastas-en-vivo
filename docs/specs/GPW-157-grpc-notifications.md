# GPW-157 — The API tells a notification service about each closed auction, over gRPC

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven Morales |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-157 (US-48) |
| Requirements | Research Task, unit 3; Implementation Task (gRPC module) |

## Context

The course asks for one internal call over gRPC. The API is the only service today: it tells the open screens with STOMP, and nobody else. This task adds a small second service that receives "this auction closed" and prepares the notices for the seller and the winner.

The service does not send e-mails yet, because the platform has no e-mail provider and does not verify addresses (see the open questions of GPW-85, #301). When it does, only this service changes.

## Domain model (DDD)

- **Bounded context:** Bidding sends the notice. The new service is outside the domain: it has no rules and no database.
- **Aggregate and entities touched:** none.
- **Domain events:** `AuctionClosed`, after the commit of the close.
- **Invariants this task must protect:**
  1. The service never delays or stops a close, a charge or a live event.
  2. No personal data goes in the call: identifiers, title, outcome and price only.

## Acceptance criteria

1. **Given** an auction that closes with a winner, **then** the service receives one call and writes two notices in its log: one for the seller and one for the winner.
2. **Given** an auction that closes without bids, **then** it writes one notice, for the seller.
3. **Given** that the service does not answer within one second, **then** the call ends with `DEADLINE_EXCEEDED`, the API writes one warning, and the auction is closed and charged as always.
4. **Given** that the service is stopped, **then** the API starts and works.
5. **Given** the same call twice, **then** the notices are written once.
6. **Given** a call without an auction identifier, **then** the service answers `INVALID_ARGUMENT`.
7. **Given** `docker compose up`, **then** both services run, and the call can be seen in their logs.

## Contract

`apps/api/src/main/proto/notifications.proto`, the only copy:

```proto
syntax = "proto3";
package liveauctions.notifications.v1;

service Notifications {
  rpc AuctionClosed(AuctionClosedRequest) returns (AuctionClosedReply);
}

enum Outcome {
  OUTCOME_UNSPECIFIED = 0;
  OUTCOME_WITH_WINNER = 1;
  OUTCOME_WITHOUT_BIDS = 2;
}

message AuctionClosedRequest {
  string auction_id = 1;
  string title = 2;
  Outcome outcome = 3;
  string seller_id = 4;
  string winner_id = 5;    // empty without bids
  string final_price = 6;  // decimal text such as "120.00", empty without bids
}

message AuctionClosedReply {
  int32 notices = 1;  // 0 when this auction was already announced
}
```

The price is text because Protocol Buffers has no decimal type, and a `double` cannot hold every amount.

| Interface | Change |
|---|---|
| REST, STOMP and database | None |
| `APP_NOTIFICATIONS_ADDRESS` | New, for example `notifications:50051`. Empty: the API does not call anybody |
| `compose.yaml`, `infra/compose.local.yml` | New service `notifications`, without a published port |

## Decisions

**Node.js for the service.** It is about 60 lines with `@grpc/grpc-js`, and the team already uses Node. It also shows what gRPC is for: a Java client and a Node server that share one contract.

**One call, not a stream.** Each close is one short message.

**No retry.** A lost notice changes nothing in the auction, and the result is on the screen and in the account. The warning in the log says which auction it was. Retries come with the e-mails, which do need them.

**Only in Docker Compose.** The criteria ask for nothing else. In QA and PROD the address stays empty, so the instances of AWS do not need more memory.

## Plan

1. `apps/notifications`: the server, its Dockerfile and its tests with `node:test`.
2. API: the `.proto`, the Maven plugin that generates the client, an output port that `ClosingService` calls after the commit, and its gRPC adapter in a thread of its own.
3. Compose, and the page of the demo in `apps/notifications/README.md`.

**Risks**

- The Maven plugin downloads `protoc` in the build. It must be in the dependency cache of the Docker image (GPW-220), or the build fails when Maven Central limits the downloads.
- The connection has no TLS. That is right inside the Compose network, and it must change before the service runs on another machine.

## Tasks

- [ ] Service with its tests
- [ ] Client in the API with its tests
- [ ] Compose and the page of the demo

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 5, 6 | Calls to the server on a free port | Service test |
| 1, 2 | An auction that closes calls a fake server with the right message | Integration |
| 3, 4 | A fake server that answers late, and no server: the auction still closes and one warning is written | Integration |
| 7 | `docker compose up`, and an auction that closes | Manual |

## Out of scope

- E-mail, SMS and push notices, and a list of notices in the web app.
- The service in AWS.

## Open questions for the Product Owner

1. Is a notice in the log of the service enough for this sprint? I propose yes: the course asks for the gRPC call, and the e-mail needs a provider and verified addresses.
