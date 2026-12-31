# Design principles and architectures

Where Live Auctions applies the design principles and the architectures that the course asks for (requirements 10 and 15). Every example points to a file on `dev`, so it can be opened and checked during the review. Jira: GPW-141.

## Summary

| Principle | Where | Why |
|---|---|---|
| Single Responsibility (SOLID S) | `BidController`, `BiddingService`, `Auction` in `apps/api` | HTTP, transaction flow and bidding rules change for different reasons |
| Open/Closed (SOLID O) | `AuctionApi` and its `mock/` and `http/` adapters in `apps/web` | The real API was added in Sprint 2 without changing any page |
| Interface Segregation (SOLID I) | One input port per use case in `application/port/in` | A controller depends only on the use cases it calls |
| Dependency Inversion (SOLID D) | Output ports in `application/port/out`, implemented by adapters | The domain and use cases do not depend on JPA, STOMP or BCrypt |
| DRY | `Auction.minimumBid()`, `ApiError`, the query `keys` in `apps/web` | One place for each rule, error shape and cache key |
| KISS | `InMemoryLoginAttempts`, the `Transactions` port | The simplest design that meets today's needs |
| YAGNI | One API replica, no message broker; Valkey only when the reads needed a cache (GPW-148) | We build what the sprint needs and record what can come later |
| Low coupling, high cohesion | Packages by feature (`auction`, `user`) and by layer inside each feature | A change to bidding stays inside `auction` |

| Architecture | Folder | Decision |
|---|---|---|
| Hexagonal (ports and adapters) | `apps/api` | [ADR-0003](adr/0003-hexagonal-api.md) |
| Component-based UI with hooks as view-models (MVVM style) and API adapters | `apps/web` | [ADR-0001](adr/0001-web-app-react-vite.md) |
| Jamstack | `apps/landing` with `apps/cms` | GPW-7, GPW-8 |

Paths below are relative to `apps/api/src/main/java/com/liveauctions/api/` for the API and to `apps/web/src/` for the web app, unless they start with `apps/`.

## Design principles

### Single Responsibility Principle (SOLID S)

*Definition:* a class or module has one reason to change.

- `auction/adapter/in/web/BidController.java` only turns HTTP into a use case call and the result into JSON. It does not know the bidding rules.
- `auction/application/BiddingService.java` only orders the steps of placing a bid: lock, idempotency check, rules, save, and events after commit.
- `auction/domain/Auction.java` holds the bidding rules (`minimumBid`, `isOpenAt`, `requireAcceptsBid`) and nothing about storage or HTTP.
- `shared/web/ApiExceptionHandler.java` is the only place that maps exceptions to HTTP status codes and error codes.

*Why:* a change to the minimum raise touches only `Auction`; a change to the URL touches only the controller.

### Open/Closed Principle (SOLID O)

*Definition:* a module is open for extension and closed for modification.

- `api/client.ts` defines the `AuctionApi` interface that every page uses.
- Sprint 1 implemented it with `api/mock/mockApi.ts`. Sprint 2 added `api/http/httpApi.ts` (REST and STOMP) as a new implementation.
- `api/index.ts` picks one of them with `VITE_API_MODE`. The pages in `pages/` did not change when the real API arrived.

*Why:* the back end could be built in parallel while the screens were already finished and tested.

### Interface Segregation Principle (SOLID I)

*Definition:* no client should depend on methods it does not use.

- The API has one small input port per use case in `auction/application/port/in/`: `PlaceBidUseCase`, `BidHistoryUseCase`, `GetAuctionUseCase`, `ListAuctionsUseCase` and `PublishAuctionUseCase`. The same holds in `user/application/port/in/` (`LoginUseCase`, `RegisterUseCase`, `CurrentUserUseCase`).
- `BidController` receives only `PlaceBidUseCase` and `BidHistoryUseCase`.
- In the web app, `api/http/httpApi.ts` splits `AuctionApi` into `CatalogApi`, `AccountsApi` and `BiddingApi`.

*Why:* tests replace only the port a class uses, and a new use case does not force changes on unrelated controllers.

### Dependency Inversion Principle (SOLID D)

*Definition:* high-level policy depends on abstractions, and the details implement those abstractions.

- The use cases depend on interfaces they own in `auction/application/port/out/`: `AuctionRepository`, `BidRepository`, `Transactions` and `AuctionEvents`.
- The details implement them in the adapters:
  - `auction/adapter/out/persistence/AuctionPersistenceAdapter.java` implements `AuctionRepository` with JPA and PostgreSQL;
  - `auction/adapter/out/realtime/StompAuctionEvents.java` implements `AuctionEvents` with STOMP;
  - `user/adapter/out/security/BCryptPasswordHasher.java` implements `user/application/port/out/PasswordHasher.java`.
- `auction/adapter/AuctionConfiguration.java` wires the framework-free services into Spring. `BiddingService` has no Spring import.

*Why:* the bidding rules can be unit-tested without a database, and the storage or the realtime technology can change without touching the use cases.

### DRY (Don't Repeat Yourself)

*Definition:* every piece of knowledge has one authoritative place.

- The minimum valid bid is computed only in `Auction.minimumBid()`. The `BID_TOO_LOW` error carries it in `params.minimum`, so the client does not need its own copy of the rule.
- The error shape `{ code, message, params }` is built only by `shared/web/ApiError.java` (`ApiError.of`, `ApiError.invalidField`).
- The TanStack Query cache keys are defined once in `lib/queries.ts` (`keys`), and every hook and realtime update uses them.

*Known gap:* `pages/AuctionRoom.tsx` still imports `minimumBid` from the mock engine (`api/mock/engine.ts`) to suggest the next amount. It is the same rule as the API, written twice. The API remains the authority, because it rejects a low bid with `BID_TOO_LOW`.

### KISS (Keep It Simple)

*Definition:* prefer the simplest solution that works.

- `user/adapter/out/security/InMemoryLoginAttempts.java` counts failed sign-ins in a `ConcurrentHashMap` instead of an external store, because the API runs one replica.
- `auction/application/port/out/Transactions.java` has a single method, `inTransaction`, instead of exposing Spring's transaction API to the use cases.
- Bids are serialized with a PostgreSQL row lock (`SELECT ... FOR UPDATE` in `auction/adapter/out/persistence/AuctionJpaRepository.java`, [ADR-0002](adr/0002-bid-concurrency.md)) instead of a distributed lock or a queue.

*Why:* fewer moving parts to deploy, explain and debug in a one-week sprint.

### YAGNI (You Aren't Gonna Need It)

*Definition:* do not build a feature until it is needed.

- No message broker or service split: one API replica and one database for the writes, as described in `infra/README.md`. The read replica and the Valkey cache came when a requirement asked for them (GPW-227, GPW-148).
- `InMemoryLoginAttempts` records in its comment that Redis can replace it later; it is not built now.
- Each spec lists what is left out on purpose in its *Out of scope* section. For example, `docs/specs/GPW-95-auth-jwt.md` leaves out refresh tokens and a login counter shared between replicas.

*Why:* time goes to the stories of the sprint, and the open doors are written down so they are not forgotten.

### Low coupling and high cohesion

*Definition:* modules depend on each other as little as possible, and each module groups what changes together.

- The API is organized by feature first (`auction/`, `user/`) and by layer inside each feature (`domain/`, `application/`, `adapter/`). Shared technical code lives only in `shared/`.
- Adapter classes such as `BidController` and `AuctionPersistenceAdapter` are package-private, so other packages can use only the ports.
- In the web app, pages and components reach the back end only through `AuctionApi` and its types (rule in [the architecture overview](README.md#front-end-structure-appsweb)). The one exception is the `minimumBid` import described under DRY.

*Why:* a change to bidding stays inside `auction/`, and replacing the persistence or the transport does not ripple into the rest of the code.

## Architectures

### Hexagonal architecture (ports and adapters) in `apps/api`

Decided in [ADR-0003](adr/0003-hexagonal-api.md).

| Layer | Folder (per feature) | Content | Depends on |
|---|---|---|---|
| Domain | `domain/` | Records and rules: `Auction`, `Bid`, `UserAccount` and their exceptions | Nothing (plain Java) |
| Application | `application/` and `application/port/in`, `application/port/out` | Use cases (`BiddingService`, `AuctionCommandService`, `AuctionQueryService`, `UserService`) and the ports | Domain |
| Inbound adapters | `adapter/in/web` | REST controllers and request and response records | Input ports |
| Outbound adapters | `adapter/out/persistence`, `adapter/out/realtime`, `adapter/out/security` | JPA, STOMP, BCrypt and JWT | Output ports, frameworks |

The dependency points inwards: adapters depend on ports, and the domain depends on nothing.

### Component-based UI with hooks as view-models and API adapters in `apps/web`

Decided in [ADR-0001](adr/0001-web-app-react-vite.md); folder structure in [the architecture overview](README.md#front-end-structure-appsweb).

| Role (MVVM style) | Folder | Example |
|---|---|---|
| View | `pages/`, `components/` | `pages/AuctionRoom.tsx`, `components/AuctionCard.tsx` |
| View-model | Hooks in `lib/` | `useAuction`, `useBidHistory`, `useWatchAuction` in `lib/queries.ts`; `useSession` in `lib/session.tsx` |
| Model and adapters | `api/` | `api/client.ts` (interface), `api/types.ts` (contract), `api/mock/` and `api/http/` (adapters) |

Views render state and send user actions. Hooks hold the server state (TanStack Query) and keep it fresh with the STOMP events (`applyEvent`). The adapters are the only code that talks to the back end.

### Jamstack in `apps/landing` with `apps/cms`

- `apps/landing` is an Astro site that becomes static HTML at build time.
- `apps/landing/src/lib/cms.ts` reads the content from the Strapi 5 headless CMS in `apps/cms` only while Astro builds the page; the browser never calls the CMS.
- The result is pre-rendered markup served as static files, with the dynamic parts (the auction app and its API) kept apart.

## References

- Martin, R. C. (2018). *Clean architecture: A craftsman's guide to software structure and design*. Prentice Hall.
- Cockburn, A. (2005). *Hexagonal architecture*. https://alistair.cockburn.us/hexagonal-architecture/
- Hunt, A., & Thomas, D. (2019). *The pragmatic programmer* (20th anniversary ed.). Addison-Wesley.
- Netlify. (n.d.). *What is Jamstack?* https://jamstack.org/what-is-jamstack/
