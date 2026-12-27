# GPW-229 — Idempotency for publishing an auction, and proof for bids, charges and webhooks

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven (Tech Lead + Backend) |
| Reviewer | Joel (Scrum Master + DevOps) |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 |
| Jira | GPW-229 |
| Requirements | Instructor's feedback of 2026-12-22 (the API must be idempotent); ADR-0002 |

## Context

Bids are idempotent: the client sends an `Idempotency-Key` header, and a repeat of the same key by the same buyer returns the first bid with `200` (ADR-0002, unique key `uq_bids_idempotency`). The Stripe charge uses an idempotency key, and a repeated webhook event answers `DUPLICATE`. Publishing an auction has nothing: a double click or a retry after a lost answer creates two auctions. This task adds the key to publishing, fixes what happens when a key is reused with different data, and proves the four cases with tests.

## Domain model (DDD)

- **Bounded contexts:** Catalog (publish), Bidding (bid), Payments (charge, webhook).
- **Invariants this task must protect:** one key of one seller creates at most one auction; one key of one buyer creates at most one bid; one winning bid is charged at most once; one Stripe event is applied at most once. A repeat never publishes a second STOMP event.
- **Domain events:** `AuctionPublished` (new in this task, see decision 8) and `BidAccepted` happen only for the first request of a key.
- **New terms:** *replay* (a request with a key already used, answered with the first result), *key reuse* (the same key with different data).

## Decisions

1. **Publish:** `POST /api/auctions` accepts the `Idempotency-Key` header (1 to 100 characters). The first request answers `201`; a repeat by the same seller with the same data answers `200` with the same auction and publishes no event. A request **without** the header is still accepted, because the Android and Windows builds already installed do not send it; the web and new builds always send it. Such a request is **not** protected: each one creates an auction, and `docs/api/openapi.yaml` says so, so nobody reads "publishing is idempotent" as true for every request.
2. **Storage:** migration `V4` (or the next free number when the code is written) adds `idempotency_key` and `request_fingerprint` to `items`, with a unique key on `(seller_id, idempotency_key)` (PostgreSQL allows many rows without a key). The fingerprint is the SHA-256 of the normalized request (title, description, category, image, prices, closing time).
3. **Order of the checks:** the service looks for the key of the seller **first**, before any rule that depends on the time. A replay that arrives after `closesAt`, or when the closing time is less than a minute away, still returns the first auction instead of `400 VALIDATION_ERROR`.
4. **Simultaneous requests:** a publish with a key locks the row of its seller (`SELECT ... FOR UPDATE`) and looks for the key in the same transaction, so a second request with the same key waits until the first one ends and then finds its auction. It compares the fingerprint **first**: the same data is answered as a replay (`200`), other data gets `409 IDEMPOTENCY_KEY_REUSED`, so a request never receives a `200` for data that it did not send. The unique key of decision 2 stays as a backstop. This replaces the first idea of catching the unique violation, which cancels the whole transaction in PostgreSQL and needs a second one.
5. **Key reuse:** the same key with different data answers `409` with a new code, `IDEMPOTENCY_KEY_REUSED`, and changes nothing. The same rule now applies to bids: today a repeat with another amount silently returns the first bid; after this task it gets `409 IDEMPOTENCY_KEY_REUSED`. The bid compares its amount with `compareTo`, because `105` and `105.00` are the same amount but not `equals`; it needs no new column.
6. **How long a key lives:** as long as the auction or bid. Keys are scoped to one seller or buyer, so two people can use the same value.
7. **Web:** the key is renewed only after a success, when the data of the form changes (so correcting the title after a timeout does not answer `409`), or after an error about the data (`VALIDATION_ERROR`, `IDEMPOTENCY_KEY_REUSED`). Every other failure keeps it: a network failure, a timeout, a `502` or a `504`, and also a `429 TOO_MANY_REQUESTS` (GPW-226) or a `401`. Those answers say nothing about an earlier try, which may already be saved, so a new key could publish the same item twice. The mock API of the web checks the key too, so both modes behave the same.
8. **The `created` event:** today `AuctionEvents` has only `bidAccepted` and `auctionClosed`, and `asyncapi.yaml` has no `created` message. This task adds `auctionPublished(Auction)` to the port, called after the commit of a first publish and never for a replay. Its STOMP adapter sends nothing for now: the web subscribes only to the topics of one auction while a room is open, so a message on a list topic would reach no one, and `asyncapi.yaml` stays as it is. GPW-227 uses the call to clear the cached lists.
9. **Charges and webhooks:** no change in behaviour; this task adds the tests that prove it and the table below to `docs/api/openapi.yaml`.

| Operation | Key | Where it is stored | A repeat returns |
|---|---|---|---|
| Publish an auction | `Idempotency-Key` header, per seller | `items (seller_id, idempotency_key)` | `200` with the first auction; `409 IDEMPOTENCY_KEY_REUSED` with other data |
| Place a bid | `Idempotency-Key` header, per buyer and auction | `bids (auction_id, user_id, idempotency_key)` | `200` with the first bid; `409 IDEMPOTENCY_KEY_REUSED` with another amount |
| Charge the winner | Derived from the payment attempt, sent to Stripe | `payment_attempts` | Stripe returns the first result; the API stores one charge |
| Stripe webhook | Stripe's event id | `provider_events` | `200` with `DUPLICATE`; nothing applied again |

## Acceptance criteria

1. **Given** the same publication sent twice with one key, even at the same time, **then** one auction exists, both answers show it (`201` and `200`), and `auctionPublished` is called once; **given** one key with different data at the same time, **then** one answer is `201` and the other `409 IDEMPOTENCY_KEY_REUSED`.
2. **Given** a repeat of a publication after a `502`, or after its closing time, **then** the answer is `200` with the first auction; **given** a `502`, then a `429`, then a success in the web, **then** all three tries send the same key.
3. **Given** the same key with a different title, **then** the answer is `409 IDEMPOTENCY_KEY_REUSED` and no auction is created.
4. **Given** a publication without the header, **then** it works as today.
5. **Given** the same bid twice, even at the same time, **then** one bid exists and one `BidAccepted` event goes out; **given** the same key with another amount, **then** `409 IDEMPOTENCY_KEY_REUSED`; **given** `105` and then `105.00` with one key, **then** `200` with the first bid.
6. **Given** the same winning bid charged twice, **then** Stripe receives the same idempotency key and one payment is stored.
7. **Given** the same Stripe event twice, **then** the second answers `DUPLICATE` and the auction changes once.
8. **Given** the contract and Postman, **then** they document the header, the replay answer, the new code and the table.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auctions` | Optional `Idempotency-Key` header; new `200` (replay) and `409` (`IDEMPOTENCY_KEY_REUSED`) |
| `POST /api/auctions/{id}/bids` | `409` can also be `IDEMPOTENCY_KEY_REUSED` |
| `ErrorCode` | `IDEMPOTENCY_KEY_REUSED` |
| `OpenApiConfiguration.CONTRACT` | The new status codes, so `OpenApiContractTest` passes |
| `AuctionEvents` | New `auctionPublished(Auction)`; no STOMP message yet |
| `apps/web` | The key on publish (real and mock API), kept as in the bid form, and the Spanish message of the new code |
| Postman | A repeated publish and a reused key in folder "2. Catalog" |

## Plan

- `NewAuction` gets the key and its fingerprint; `PublishAuctionUseCase` returns whether it was a replay, like `BidPlacement`.
- `AuctionService.publish` looks for the key before `requireClosingAfter`; `AuctionPersistenceAdapter` locks the seller and looks for the key in the same transaction, then inserts with the key; `V4__auction_idempotency.sql` or the next free number.
- `BiddingService.placeLocked` compares the amount of the replayed bid.
- Tests: two threads publishing with one key on PostgreSQL (Testcontainers), the bid case, a fake payment provider that receives two charges, and the webhook twice.

## Tasks

- [ ] Migration, domain, adapter and `auctionPublished` for publishing, with tests of criteria 1 to 4
- [ ] Key reuse for bids, with tests of criterion 5
- [ ] Tests of criteria 6 and 7
- [ ] Contract, `OpenApiConfiguration`, Postman and the web (real and mock API)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 4 | Integration tests with two threads and one key on PostgreSQL | Integration |
| 2 | Integration test with a clock after `closesAt`; web test of `502`, then `429`, then success with the same key | Integration and unit |
| 5 | Integration test with two threads, one with another amount, and one with `105` and `105.00` | Integration |
| 6 | Test of `ChargeWinnerService` with a fake provider that records the key | Unit |
| 7 | Webhook controller test with the same signed event twice | Integration |
| 8 | `OpenApiContractTest`; Newman in CI | Integration |

## Out of scope

- Keys for register and sign in: register already rejects a second account with `EMAIL_TAKEN`, and sign in changes nothing.
- Expiring old keys.

## Open questions for the Product Owner

1. Is changing the bid answer for a reused key with another amount (from `200` to `409`) acceptable? The web always sends a new key for a new amount, so it does not see the change. **Answered by the Product Owner on 2026-12-24: accepted.**
