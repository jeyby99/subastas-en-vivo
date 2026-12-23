# GPW-229 — Idempotency for publishing an auction, and proof for bids, charges and webhooks

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven (Tech Lead + Backend) |
| Reviewer | Joel (Scrum Master + DevOps) |
| Approved by (Product Owner) and date | |
| Jira | GPW-229 |
| Requirements | Instructor's feedback of 2026-12-22 (the API must be idempotent); ADR-0002 |

## Context

Bids are idempotent: the client sends an `Idempotency-Key` header, and a repeat of the same key by the same buyer returns the first bid with `200` (ADR-0002, unique key `uq_bids_idempotency`). The Stripe charge uses an idempotency key, and a repeated webhook event answers `DUPLICATE`. Publishing an auction has nothing: a double click or a retry after a lost answer creates two auctions. This task adds the key to publishing, fixes what happens when a key is reused with different data, and proves the four cases with tests.

## Domain model (DDD)

- **Bounded contexts:** Catalog (publish), Bidding (bid), Payments (charge, webhook).
- **Invariants this task must protect:** one key of one seller creates at most one auction; one key of one buyer creates at most one bid; one winning bid is charged at most once; one Stripe event is applied at most once. A repeat never publishes a second STOMP event.
- **Domain events:** `AuctionPublished` (the `created` STOMP event) and `BidAccepted` go out only for the first request of a key.
- **New terms:** *replay* (a request with a key already used, answered with the first result), *key reuse* (the same key with different data).

## Decisions

1. **Publish:** `POST /api/auctions` accepts the `Idempotency-Key` header (1 to 100 characters). The first request answers `201`; a repeat by the same seller with the same data answers `200` with the same auction and publishes no event. A request **without** the header is still accepted, because the Android and Windows builds already installed do not send it; the web and new builds always send it.
2. **Storage:** migration `V4` adds `idempotency_key` and `request_fingerprint` to `items`, with a unique key on `(seller_id, idempotency_key)` (PostgreSQL allows many rows without a key). The fingerprint is the SHA-256 of the normalized request (title, description, category, image, prices, closing time).
3. **Simultaneous requests:** both try to insert; the unique key lets one in. The other catches the violation, reads the auction of that key and answers it as a replay. No lock is held while waiting.
4. **Key reuse:** the same key with different data answers `409` with a new code, `IDEMPOTENCY_KEY_REUSED`, and changes nothing. The same rule now applies to bids: today a repeat with another amount silently returns the first bid; after this task it gets `409 IDEMPOTENCY_KEY_REUSED`. The bid compares its amount, so it needs no new column.
5. **How long a key lives:** as long as the auction or bid. Keys are scoped to one seller or buyer, so two people can use the same value.
6. **Web:** one key per attempt to publish, created when the form is opened and renewed after a success or an error that is not a network failure, so a retry after a timeout reuses it.
7. **Charges and webhooks:** no change in behaviour; this task adds the tests that prove it and the table below to `docs/api/openapi.yaml`.

| Operation | Key | Where it is stored | A repeat returns |
|---|---|---|---|
| Publish an auction | `Idempotency-Key` header, per seller | `items (seller_id, idempotency_key)` | `200` with the first auction; `409 IDEMPOTENCY_KEY_REUSED` with other data |
| Place a bid | `Idempotency-Key` header, per buyer and auction | `bids (auction_id, user_id, idempotency_key)` | `200` with the first bid; `409 IDEMPOTENCY_KEY_REUSED` with another amount |
| Charge the winner | Derived from the payment attempt, sent to Stripe | `payment_attempts` | Stripe returns the first result; the API stores one charge |
| Stripe webhook | Stripe's event id | `provider_events` | `200` with `DUPLICATE`; nothing applied again |

## Acceptance criteria

1. **Given** the same publication sent twice with one key, even at the same time, **then** one auction exists, both answers show it (`201` and `200`), and one `created` event goes out.
2. **Given** the same key with a different title, **then** the answer is `409 IDEMPOTENCY_KEY_REUSED` and no auction is created.
3. **Given** a publication without the header, **then** it works as today.
4. **Given** the same bid twice, even at the same time, **then** one bid exists and one `BidAccepted` event goes out; **given** the same key with another amount, **then** `409 IDEMPOTENCY_KEY_REUSED`.
5. **Given** the same winning bid charged twice, **then** Stripe receives the same idempotency key and one payment is stored.
6. **Given** the same Stripe event twice, **then** the second answers `DUPLICATE` and the auction changes once.
7. **Given** the contract and Postman, **then** they document the header, the replay answer, the new code and the table.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auctions` | Optional `Idempotency-Key` header; new `200` (replay) and `409` (`IDEMPOTENCY_KEY_REUSED`) |
| `POST /api/auctions/{id}/bids` | `409` can also be `IDEMPOTENCY_KEY_REUSED` |
| `ErrorCode` | `IDEMPOTENCY_KEY_REUSED` |
| `OpenApiConfiguration.CONTRACT` | The new status codes, so `OpenApiContractTest` passes |
| `apps/web` | The key on publish and the Spanish message of the new code |
| Postman | A repeated publish and a reused key in folder "2. Catalog" |

## Plan

- `NewAuction` gets the key and its fingerprint; `PublishAuctionUseCase` returns whether it was a replay, like `BidPlacement`.
- `AuctionPersistenceAdapter.create` inserts with the key and handles the unique violation; `V4__auction_idempotency.sql`.
- `BiddingService.placeLocked` compares the amount of the replayed bid.
- Tests: two threads publishing with one key on PostgreSQL (Testcontainers), the bid case, a fake payment provider that receives two charges, and the webhook twice.

## Tasks

- [ ] Migration, domain and adapter for publishing, with tests of criteria 1 to 3
- [ ] Key reuse for bids, with tests of criterion 4
- [ ] Tests of criteria 5 and 6
- [ ] Contract, `OpenApiConfiguration`, Postman and the web

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Integration tests with two threads and one key on PostgreSQL | Integration |
| 4 | Integration test with two threads, and one with another amount | Integration |
| 5 | Test of `ChargeWinnerService` with a fake provider that records the key | Unit |
| 6 | Webhook controller test with the same signed event twice | Integration |
| 7 | `OpenApiContractTest`; Newman in CI | Integration |

## Out of scope

- Keys for register and sign in: register already rejects a second account with `EMAIL_TAKEN`, and sign in changes nothing.
- Expiring old keys.

## Open questions for the Product Owner

1. Is changing the bid answer for a reused key with another amount (from `200` to `409`) acceptable? The web always sends a new key for a new amount, so it does not see the change.
