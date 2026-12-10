# GPW-96 — Implement the auctions API and Flyway schema: list, detail and publish

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Steven |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-09 |
| Jira | GPW-96, stories GPW-63 (US-05), GPW-64 (US-06), GPW-65 (US-07) |
| Requirements | FR-006, FR-007, FR-008, FR-009, BR-004, BR-007, BR-021, UC-02, UC-04, PO-03, PO-04 |

## Context

Visitors browse open auctions and sellers publish items. This task creates the database schema
with Flyway, from the model of GPW-33 and the constraints of ADR-0002, and the Catalog endpoints
of the OpenAPI contract (GPW-94). It also sets up the hexagonal layout of `apps/api`, recorded in
ADR-0003. The spec is written after the code: pull request #49 (schema, list and detail), #62
(publish for the seller in the token) and #67 (ADR-0003), all merged into `dev` on 2026-12-03.

## Domain model (DDD)

- **Bounded context:** Catalog, with the `Auction` aggregate shared with Bidding.
- **Aggregate and entities touched:** aggregate root `Auction`, with its item (title, description,
  category, image, starting price) and its `Seller`. Value object `NewAuction` for publishing.
- **Invariants this task must protect:**
  - A new auction opens at once (`OPEN`), with the starting price as current price, a minimum raise
    of $5, no bids and `version = 1`.
  - The title has 3 to 120 characters, the description at most 2000, and the starting price is at
    least $1.00 with at most two decimals.
  - The auction closes at least one minute after the server time.
  - The seller is the user of the token, never a field of the request.
- **Domain events published or consumed:** none yet. `created` events are out of scope.
- **New terms:** none.

## Acceptance criteria

1. **Given** the Flyway `V1` migration, **when** the API starts on an empty PostgreSQL 17,
   **then** it creates `users`, `user_roles`, `items`, `auctions` and `bids` with their checks, and
   Hibernate validates the entities against them (`ddl-auto=validate`).
2. **Given** any visitor, **when** they call `GET /api/auctions`, **then** the API lists the
   auctions without a token, the soonest to close first, and filters by `status`, `category` and the
   text `q`.
3. **Given** a search text with `%` or `_`, **then** it is matched as plain text, not as a wildcard.
4. **Given** an auction id, **when** a visitor calls `GET /api/auctions/{id}`, **then** the API
   answers the auction with the fields of the contract; an unknown or malformed id answers
   `404 NOT_FOUND`.
5. **Given** a signed-in user with the `SELLER` role and a valid listing, **when** they call
   `POST /api/auctions`, **then** the API answers `201` with a `Location` header and the auction
   open at once, with the seller taken from the token.
6. **Given** no token, **then** publishing answers `401`; **given** a token without the `SELLER`
   role, **then** it answers `403`.
7. **Given** an invalid title, price or closing time, or an unknown filter value, **then** the API
   answers `400 VALIDATION_ERROR` with the field name in `params.field`, and saves nothing.
8. **Given** the load balancer, **when** it calls `GET /actuator/health`, **then** the API answers
   `UP` without details.
9. **Given** a browser call from the web, Android (`https://localhost`) or desktop (`app://web`)
   origin of the environment, **then** CORS allows it; another origin is refused.

## Contract

| Interface | Change |
|---|---|
| `GET /api/auctions?status=&category=&q=` | New. Public. List of `Auction` |
| `GET /api/auctions/{id}` | New. Public. `Auction`; `404 NOT_FOUND` |
| `POST /api/auctions` | New. Role `SELLER`. Body `NewAuction`; `201` with `Location`; `400`, `401`, `403` |
| `GET /actuator/health` | New. Public, no details |
| Database | Flyway `V1__create_auction_schema.sql` |
| Configuration | `APP_CORS_ALLOWED_ORIGINS` per environment |

## Plan

| Layer | Files |
|---|---|
| Schema | `db/migration/V1__create_auction_schema.sql`: checks on prices, statuses and categories; `UNIQUE (auction_id, user_id, idempotency_key)` and the winner bid tied to its own auction (ADR-0002); indexes for the list and the history |
| Domain | `auction/domain`: `Auction`, `NewAuction`, `Seller`, `Category`, `AuctionStatus` and the exceptions |
| Use cases | `ListAuctionsUseCase`, `GetAuctionUseCase`, `PublishAuctionUseCase`; `AuctionService` |
| Adapters | `AuctionController` (web), `AuctionPersistenceAdapter` with `AuctionJpaRepository` (JPA, join fetch of the seller to avoid N+1) |
| Shared | `CorsConfiguration`, `ApiExceptionHandler`, `ApiError` |
| Architecture | `docs/architecture/adr/0003-hexagonal-api.md` |

## Tasks

- [x] Spring Boot 4 project for `apps/api` with Java 17 (`d55ac3b`).
- [x] Flyway `V1` schema from the GPW-33 model with the ADR-0002 constraints (`2d657ae`).
- [x] Auction domain with the publishing rules and their unit tests (`98827c7`).
- [x] Use cases, ports and an in-memory test (`92dfebc`).
- [x] JPA adapter with PostgreSQL integration tests (`ca4f8a7`, `c4a4f95`).
- [x] Public endpoints with contract errors, CORS and the health check (`820d318`), pull request #49.
- [x] `POST /api/auctions` for the seller in the token (`9b98217`), pull request #62.
- [x] ADR-0003, pull request #67.
- [ ] Deployed in QA and PROD and listed from web, mobile and desktop (waits for GPW-113).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Every Testcontainers test applies `V1` on `postgres:17-alpine`; `ApiApplicationTests.contextLoads` validates the entities | Integration |
| 2, 3 | `AuctionPersistenceAdapterTest.filtersByCategoryAndTextAndListsTheSoonestClosingFirst`, `treatsLikeWildcardsTypedByTheUserAsPlainText`, `AuctionControllerTest.listsAuctionsFilteredByText` | Integration |
| 4 | `AuctionControllerTest.returnsTheAuctionDetailsWithTheContractFields`, `answersNotFoundForAnUnknownOrMalformedId` | Integration |
| 5 | `AuctionControllerTest.publishesAnAuctionForTheSellerInTheToken`, `AuctionServiceTest.publishesAnOpenAuctionWithTheStartingPriceAsCurrentPrice` | Integration, unit |
| 6 | `AuctionControllerTest.publishingWithoutATokenAnswersUnauthorized`, `publishingWithoutTheSellerRoleAnswersForbidden` | Integration |
| 7 | `NewAuctionTest` (7 tests), `AuctionControllerTest.rejectsAnAuctionThatClosesInLessThanAMinute`, `rejectsAnUnknownStatusFilterWithTheFieldName` | Unit, integration |
| 8 | `AuctionControllerTest.publishesTheHealthCheckForTheLoadBalancer` | Integration |
| 9 | `AuctionControllerTest.allowsTheDesktopAppOriginAndRejectsOthers` | Integration |

## Out of scope

- Photo upload and up to 5 images (US-07): the API accepts one optional `imageUrl` for now.
- Editing or cancelling a listing before the first bid.
- Closing auctions on schedule and the `status` events (Sprint 3).
- Pagination of the list.

## Open questions for the Product Owner

- US-07 asks for up to 5 images. Is one photo address enough for the Sprint 2 demo, with upload
  and the 5-image limit in Sprint 3?
