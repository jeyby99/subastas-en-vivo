# ADR-0003: Hexagonal architecture, organized by feature, for the API

- **Jira:** GPW-96 (Definition of Done); applied in GPW-95, GPW-97 and GPW-98
- **Status:** Proposed. Waiting for team review.
- **Date:** 2026-12-03

## Context

`apps/api` holds the rules that make Live Auctions trustworthy: who may bid, the minimum raise, closing by server time and one bid at a time per auction (ADR-0002). These rules must not depend on Spring, JPA or HTTP details, because those details change: Sprint 2 uses PostgreSQL and an in-memory STOMP broker, and Sprint 3 may add Stripe and a broker relay. Four people work on the API in one-week sprints, so a new developer must find code by feature and test rules without starting a database.

## Options

| Criterion | Layers by type (`controllers/`, `services/`, `repositories/`) | Hexagonal by feature (`auction/`, `user/`, `shared/`) |
|---|---|---|
| Where a feature lives | Spread over three or four folders | One folder per feature |
| Business rules | Often mixed with JPA entities and controllers | In `domain`, plain Java |
| Unit tests | Usually need Spring or mocks of framework classes | Plain JUnit with in-memory fakes, milliseconds |
| Swapping a technology | Touches services | Only a new adapter |
| Learning curve | Lower | Higher: ports, adapters and wiring |

## Decision

Each feature (`auction`, `user`) has the same four parts; `shared` holds what the whole API uses (security, error format, realtime endpoint).

| Package | Contains | May depend on |
|---|---|---|
| `domain` | Records, rules and business exceptions (`Auction.requireAcceptsBid`, `NewBid`) | Plain Java only |
| `application/port/in` | One interface per use case (`PlaceBidUseCase`, `BidHistoryUseCase`) | `domain` |
| `application/port/out` | What the application needs from outside (`BidRepository`, `Transactions`, `AuctionEvents`) | `domain` |
| `application` | Services that run a use case step by step (`BiddingService`) | `domain`, ports |
| `adapter/in/web` | Controllers and JSON shapes (`BidController`, `BidResponse`) | Spring Web, ports in |
| `adapter/out/*` | JPA, BCrypt, JWT, STOMP (`BidPersistenceAdapter`, `StompAuctionEvents`) | Spring, ports out |
| `adapter/*Configuration` | The only place that creates services with their adapters | Everything |

**Rule:** dependencies point inward. `domain` and `application` never import `org.springframework`; transactions and events are ports too.

### How the principles show in the code

- **Single responsibility (S):** `BiddingService` and `AuctionCommandService` change for different reasons, so they are different classes. Rules live in `Auction`, not in the controller.
- **Open/closed (O):** realtime events were added in GPW-98 with a new adapter (`StompAuctionEvents`) and one constructor argument; no rule changed.
- **Liskov substitution (L):** the unit tests replace `BidRepository` and `Transactions` with in-memory fakes, and the service behaves the same.
- **Interface segregation (I):** one small interface per use case. A reader of the bid history never sees the method that places a bid.
- **Dependency inversion (D):** controllers depend on use case interfaces; services depend on ports they define, and adapters implement them.

```java
// application: the flow, with no framework import
BidPlacement placement = transactions.inTransaction(() -> placeLocked(auctionId, bidderId, newBid));
if (!placement.replayed()) {
    events.bidAccepted(placement.auction(), placement.bid()); // after commit
}
```

- **DRY:** each rule is written once, in the domain (`minimumBid()`), and reused by the service and the tests. The error shape `{ code, message, params }` is built in one place (`ApiExceptionHandler`).
- **KISS:** a single deployable Spring Boot application, not microservices; JPA entities stay inside the persistence adapter.
- **YAGNI:** no status events, broker relay or Redis until a feature needs them (closing in M4, two replicas in Sprint 3).

## Consequences

- Positive: business rules are tested in milliseconds without Spring (`AuctionBiddingTest`, `BiddingServiceTest`); each adapter is tested once against real PostgreSQL and a real STOMP client (Testcontainers). A new technology means a new adapter, not a rewrite.
- Negative: more files per feature (ports, records that mirror JSON, a configuration class) and a small mapping cost between JPA entities and domain records.
- Review rule: a pull request that adds `org.springframework` to `domain` or `application`, or a rule to a controller, should be changed before it is merged.

## Evidence

GPW-95 (PR #62), GPW-96 (PRs #49 and #62), GPW-97 (PR #65) and GPW-98 (PR #66) follow this layout; 66 API tests pass.

## Automated check (GPW-228)

Since GPW-228, `apps/api/src/test/java/com/liveauctions/api/HexagonalArchitectureTest.java` (ArchUnit) checks these rules on every build, so the review rule above no longer depends on a reviewer noticing:

1. Classes in `domain` depend only on Java and on other `domain` classes.
2. Classes in `application` depend only on Java, the domain and the application layer (services and ports).
3. The adapters of one module do not use the adapters of another module.
4. Inbound adapters (`adapter.in`) do not use outbound adapters (`adapter.out`), and the other way round.
5. Controllers (`adapter.in.web`) call input ports only: never a service class or an output port.
6. Services are created only by the configuration class of their module (`<module>.adapter`).
7. `shared` does not depend on the use cases or the adapters of any module.
8. Command services do not use `AuctionQueries`, and query services do not use `AuctionRepository` or `BidRepository` (GPW-227, ADR-0007).

**Allowed exceptions**, all through ports and checked against the code of 2026-12-22:

- `payment.adapter.in.auction.ChargeWinnerOnClose` implements the auction output port `WinnerPayments`: closing an auction asks for a charge without knowing Stripe.
- `payment.adapter.out.realtime.AuctionStatusNotifier` uses the auction input port `CurrentAuctionUseCase` (a read of the command side, GPW-227) and output port `AuctionEvents`, so a payment result goes out with the same status event as a closing.
- The payment services use the auction output port `Transactions`, the one transaction helper of the API.
- `auction.domain.Auction` uses `payment.domain.PaymentStatus`, because an auction shows the status of its payment.
- `shared.web.ApiExceptionHandler` knows the domain exceptions of the auction and user modules, to turn them into the error shape of the contract.

The ports and adapters of each module, as built, are drawn in [`hexagonal-ports.md`](../hexagonal-ports.md).
